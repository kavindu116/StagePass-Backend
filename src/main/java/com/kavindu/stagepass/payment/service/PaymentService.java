package com.kavindu.stagepass.payment.service;

import com.kavindu.stagepass.common.exception.BusinessRuleException;
import com.kavindu.stagepass.common.exception.HoldExpiredException;
import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.common.util.Json;
import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Enums.PaymentMethods;
import com.kavindu.stagepass.entity.Enums.PaymentProvider;
import com.kavindu.stagepass.entity.Enums.PaymentStatus;
import com.kavindu.stagepass.entity.Enums.ShowSeatStatus;
import com.kavindu.stagepass.entity.OrderItems;
import com.kavindu.stagepass.entity.Orders;
import com.kavindu.stagepass.entity.Payments;
import com.kavindu.stagepass.entity.ShowSeats;
import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.event.repository.ShowSeatRepository;
import com.kavindu.stagepass.order.repository.OrderItemRepository;
import com.kavindu.stagepass.order.repository.OrderRepository;
import com.kavindu.stagepass.order.repository.TicketRepository;
import com.kavindu.stagepass.payment.event.BookingConfirmedEvent;
import com.kavindu.stagepass.payment.payhere.PayHereNotification;
import com.kavindu.stagepass.payment.payhere.PayHereProperties;
import com.kavindu.stagepass.payment.payhere.PayHereSigner;
import com.kavindu.stagepass.payment.payhere.PaymentSessionResponse;
import com.kavindu.stagepass.payment.repository.OutboxEventRepository;
import com.kavindu.stagepass.payment.repository.PaymentRepository;
import com.kavindu.stagepass.payment.repository.PaymentWebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final String PROVIDER = PaymentProvider.PAYHERE.name();
    private static final Set<String> WALLETS = Set.of("EZCASH", "MCASH", "GENIE", "FRIMI", "PAYAPP", "VISHWA");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TicketRepository ticketRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentWebhookEventRepository webhookInbox;
    private final OutboxEventRepository outbox;
    private final PayHereSigner signer;
    private final PayHereProperties payHere;
    private final ApplicationEventPublisher events;

    // ------------------------------------------------------------------ checkout

    /** The signed fields for PayHere's checkout form. The merchant secret never leaves the server. */
    @Transactional(readOnly = true)
    public PaymentSessionResponse createSession(String orderRef) {
        Orders order = orderRepository.findByPublicRef(orderRef)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRef));
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessRuleException("This order can't be paid (it is " + order.getStatus() + ")");
        }
        if (order.getHoldExpiresAt().isBefore(Instant.now())) {
            throw new HoldExpiredException();
        }

        int tickets = orderItemRepository.findSeatIdsByOrderId(order.getId()).size();
        String[] name = splitName(order.getContactName());
        String frontend = payHere.frontendUrl().replaceAll("/$", "");

        Map<String, String> f = new LinkedHashMap<>();
        f.put("merchant_id", signer.merchantId());
        f.put("return_url", frontend + "/booking/" + orderRef);
        f.put("cancel_url", frontend + "/checkout/payment?order=" + orderRef + "&status=cancelled");
        f.put("notify_url", payHere.notifyUrl());
        f.put("order_id", orderRef);
        f.put("items", order.getShow().getEvent().getTitle() + " - " + tickets + " ticket(s)");
        f.put("currency", order.getCurrency());
        f.put("amount", PayHereSigner.formatAmount(order.getTotal()));
        f.put("first_name", name[0]);
        f.put("last_name", name[1]);
        f.put("email", order.getContactEmail());
        f.put("phone", order.getContactPhone() == null ? "0000000000" : order.getContactPhone());
        f.put("address", "N/A");
        f.put("city", order.getShow().getEvent().getVenue().getCity());
        f.put("country", "Sri Lanka");
        f.put("hash", signer.checkoutHash(orderRef, order.getTotal(), order.getCurrency()));

        return new PaymentSessionResponse(payHere.mode(), payHere.checkoutUrl(), f);
    }

    // ------------------------------------------------------------------ webhook

    /**
     * PayHere's server-to-server notification. Everything below runs in ONE transaction:
     * either the order is confirmed with SOLD seats, a payment row, tickets and an outbox event — or nothing is.
     */
    @Transactional
    public WebhookResult handlePayHereNotification(PayHereNotification n) {
        // 1) Authentic? Anyone can POST to this URL, so the signature is the only proof it's PayHere.
        if (!signer.verify(n.merchantId(), n.orderId(), n.payhereAmount(), n.payhereCurrency(), n.statusCode(), n.md5sig())) {
            log.warn("Rejected PayHere notification with a bad signature (order {})", n.orderId());
            throw new InvalidSignatureException("Invalid payment notification signature");
        }

        // 2) Seen before? (gateways retry) — atomic, also safe when two copies arrive at the same instant
        if (webhookInbox.insertIfAbsent(PROVIDER, n.eventKey(), Json.of(n.raw())) == 0) {
            log.info("Duplicate PayHere notification {} ignored", n.eventKey());
            return WebhookResult.DUPLICATE;
        }

        WebhookResult result = process(n);
        webhookInbox.markProcessed(PROVIDER, n.eventKey());
        log.info("PayHere notification {} for order {} -> {}", n.eventKey(), n.orderId(), result);
        return result;
    }

    private WebhookResult process(PayHereNotification n) {
        // 3) Lock the order row: two notifications for the same order are handled one after the other
        Orders order = orderRepository.findByPublicRefForUpdate(n.orderId()).orElse(null);
        if (order == null) {
            log.warn("PayHere notification for unknown order {}", n.orderId());
            return WebhookResult.UNKNOWN_ORDER;
        }

        // 4) Paid the right amount, in the right currency?
        BigDecimal paid = new BigDecimal(n.payhereAmount());
        if (paid.compareTo(order.getTotal()) != 0 || !order.getCurrency().equals(n.payhereCurrency())) {
            savePayment(order, n, PaymentStatus.FAILED, "Amount/currency mismatch: got " + n.payhereAmount() + " " + n.payhereCurrency());
            log.error("Order {}: paid {} {} but total is {} {}", order.getPublicRef(), n.payhereAmount(),
                    n.payhereCurrency(), order.getTotal(), order.getCurrency());
            return WebhookResult.REJECTED;
        }

        return switch (n.statusCode()) {
            case PayHereNotification.SUCCESS -> confirm(order, n);
            case PayHereNotification.FAILED, PayHereNotification.CANCELED -> {
                savePayment(order, n, PaymentStatus.FAILED, n.statusMessage());
                yield WebhookResult.PAYMENT_FAILED;          // order stays PENDING: the customer can try again
            }
            case PayHereNotification.CHARGED_BACK -> {
                log.warn("Charge-back on order {} — needs manual review", order.getPublicRef());
                yield WebhookResult.IGNORED;
            }
            default -> WebhookResult.IGNORED;                // 0 = pending: wait for the final status
        };
    }

    private WebhookResult confirm(Orders order, PayHereNotification n) {
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            savePayment(order, n, PaymentStatus.FAILED, "Second payment for a confirmed order - refund required");
            log.error("Order {} was already confirmed; payment {} must be refunded", order.getPublicRef(), n.paymentId());
            return WebhookResult.DUPLICATE_PAYMENT;
        }
        // PENDING, or EXPIRED (late webhook: the customer DID pay — sell the seats if they're still free)
        if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.EXPIRED) {
            log.warn("Order {} is {} — payment {} ignored", order.getPublicRef(), order.getStatus(), n.paymentId());
            return WebhookResult.IGNORED;
        }

        // 5) Lock the seats (SELECT ... FOR UPDATE, in id order) and re-check them under the lock
        List<Long> seatIds = orderItemRepository.findSeatIdsByOrderId(order.getId());
        List<ShowSeats> seats = showSeatRepository.lockByIdIn(seatIds);
        boolean allFree = seats.size() == seatIds.size()
                && seats.stream().allMatch(ss -> ss.getStatus() == ShowSeatStatus.AVAILABLE);
        if (!allFree) {
            // Another order bought them first (e.g. this hold expired and someone else held + paid).
            order.setStatus(OrderStatus.FAILED);
            savePayment(order, n, PaymentStatus.SUCCEEDED, "Paid but seats were already sold - refund required");
            log.error("Order {}: payment {} succeeded but seats were taken — REFUND REQUIRED", order.getPublicRef(), n.paymentId());
            return WebhookResult.PAID_BUT_SEATS_GONE;
        }

        // 6) Sell. Each UPDATE also checks @Version (optimistic lock) as a second safety net.
        Instant now = Instant.now();
        seats.forEach(ss -> {
            ss.setStatus(ShowSeatStatus.SOLD);
            ss.setSoldAt(now);
        });
        order.setStatus(OrderStatus.CONFIRMED);
        order.setConfirmedAt(now);
        savePayment(order, n, PaymentStatus.SUCCEEDED, null);

        // 7) One ticket per seat. DB index ux_tickets_live_seat makes a 2nd live ticket for a seat impossible.
        List<OrderItems> items = orderItemRepository.findAllByOrderIdIn(List.of(order.getId()));
        ticketRepository.saveAll(items.stream()
                .map(oi -> Tickets.builder().order(order).orderItem(oi).showSeat(oi.getShowSeat()).build())
                .toList());

        // 8) Outbox: "send the e-tickets" — committed together with the booking
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderRef", order.getPublicRef());
        payload.put("orderId", order.getId());
        payload.put("email", order.getContactEmail());
        payload.put("showId", order.getShow().getId());
        payload.put("seatIds", seatIds);
        payload.put("total", order.getTotal().toPlainString());
        outbox.append("ORDER", order.getPublicRef(), "booking.confirmed", Json.of(payload));

        // 9) After COMMIT: drop the Redis hold + push SOLD to every open seat map
        events.publishEvent(new BookingConfirmedEvent(order.getPublicRef(), order.getShow().getId(), seatIds, order.getHoldId()));
        return WebhookResult.CONFIRMED;
    }

    private void savePayment(Orders order, PayHereNotification n, PaymentStatus status, String reason) {
        // Same PayHere payment can notify more than once with different statuses -> update, don't duplicate
        Payments payment = paymentRepository
                .findByProviderAndProviderPaymentId(PaymentProvider.PAYHERE, n.paymentId())
                .orElseGet(() -> Payments.builder().order(order).provider(PaymentProvider.PAYHERE)
                        .providerPaymentId(n.paymentId()).build());
        payment.setAmount(new BigDecimal(n.payhereAmount()));
        payment.setCurrency(n.payhereCurrency());
        payment.setMethod(method(n.method()));
        payment.setCardLast4(last4(n.cardNo()));
        payment.setStatus(status);
        payment.setFailureReason(reason == null ? null : reason.substring(0, Math.min(255, reason.length())));
        paymentRepository.save(payment);
    }

    private static PaymentMethods method(String payHereMethod) {
        if (payHereMethod == null) return null;
        String m = payHereMethod.toUpperCase(Locale.ROOT);
        if (m.equals("VISA") || m.equals("MASTER") || m.equals("AMEX")) return PaymentMethods.CARD;
        if (WALLETS.contains(m)) return PaymentMethods.WALLET;
        return PaymentMethods.BANK;
    }

    private static String last4(String maskedCard) {
        if (maskedCard == null) return null;
        String digits = maskedCard.replaceAll("\\D", "");
        return digits.length() >= 4 ? digits.substring(digits.length() - 4) : null;
    }

    private static String[] splitName(String fullName) {
        String n = fullName == null ? "" : fullName.trim();
        int space = n.indexOf(' ');
        return space < 0 ? new String[]{n, "-"} : new String[]{n.substring(0, space), n.substring(space + 1).trim()};
    }
}
