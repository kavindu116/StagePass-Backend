package com.kavindu.stagepass.order.service;

import com.kavindu.stagepass.common.exception.HoldExpiredException;
import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.common.exception.SeatUnavailableException;
import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Enums.ShowSeatStatus;
import com.kavindu.stagepass.entity.Event;
import com.kavindu.stagepass.entity.OrderItems;
import com.kavindu.stagepass.entity.Orders;
import com.kavindu.stagepass.entity.ShowSeats;
import com.kavindu.stagepass.entity.Shows;
import com.kavindu.stagepass.entity.Tickets;
import com.kavindu.stagepass.event.repository.ShowSeatRepository;
import com.kavindu.stagepass.order.dto.CreateOrderRequest;
import com.kavindu.stagepass.order.dto.MyOrderResponse;
import com.kavindu.stagepass.order.dto.OrderResponse;
import com.kavindu.stagepass.order.repository.OrderItemRepository;
import com.kavindu.stagepass.order.repository.OrderRepository;
import com.kavindu.stagepass.order.repository.TicketRepository;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import com.kavindu.stagepass.auth.AuthUser;
import com.kavindu.stagepass.common.exception.ConflictException;
import com.kavindu.stagepass.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Turns a Redis hold into a PENDING order in Postgres (the "Continue to payment" step).
 * The seats are NOT sold yet — that only happens when the payment webhook confirms (PaymentService).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final String REF_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final TicketRepository ticketRepository;
    private final ShowSeatRepository showSeatRepository;
    private final UserRepository userRepository;
    private final SeatHoldStore holdStore;

    @Value("${app.fees.per-ticket:150.00}")
    private BigDecimal feePerTicket;

    /**
     * Idempotent twice over:
     *  - same Idempotency-Key header (double-clicked button, client retry) -> same order back
     *  - same hold (two tabs) -> same order back; the DB's UNIQUE(hold_id) is the final guard
     */
    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey, Long userId) {
        if (idempotencyKey != null) {
            Optional<Orders> previous = orderRepository.findByIdempotencyKey(idempotencyKey);
            if (previous.isPresent()) {
                return toResponse(ownedBy(previous.get(), userId));
            }
        }
        Optional<Orders> forHold = orderRepository.findByHoldId(request.holdId());
        if (forHold.isPresent()) {
            return toResponse(ownedBy(forHold.get(), userId));
        }

        SeatHoldStore.Hold hold = holdStore.find(request.holdId()).orElseThrow(HoldExpiredException::new);
        List<ShowSeats> seats = showSeatRepository.findWithDetailsByIdIn(hold.seatIds());
        if (seats.size() != hold.seatIds().size()) {
            throw new HoldExpiredException();
        }

        List<String> sold = seats.stream()
                .filter(ss -> ss.getStatus() != ShowSeatStatus.AVAILABLE)
                .map(OrderService::label)
                .toList();
        if (!sold.isEmpty()) {
            throw new SeatUnavailableException(sold);
        }

        BigDecimal subtotal = seats.stream().map(ss -> ss.getTier().getPrice()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fee = feePerTicket.multiply(BigDecimal.valueOf(seats.size()));
        Shows show = seats.get(0).getShow();
        CreateOrderRequest.Contact contact = request.contact();

        Orders order = orderRepository.save(Orders.builder()
                .publicRef(newPublicRef())
                .user(userRepository.getReferenceById(userId))
                .show(show)
                .subtotal(subtotal)
                .serviceFee(fee)
                .discount(BigDecimal.ZERO)
                .total(subtotal.add(fee))                 // the DB CHECK re-verifies this sum
                .contactName(contact.name().trim())
                .contactEmail(contact.email().trim().toLowerCase())
                .contactPhone(contact.phone() == null || contact.phone().isBlank() ? null : contact.phone().trim())
                .idempotencyKey(idempotencyKey)
                .holdId(request.holdId())
                .holdExpiresAt(Instant.now().plus(hold.remaining()))
                .build());

        Map<String, String> attendeeBySeat = request.attendees() == null ? Map.of()
                : request.attendees().stream()
                .filter(a -> a.name() != null && !a.name().isBlank())
                .collect(Collectors.toMap(a -> a.seat().toUpperCase(), a -> a.name().trim(), (a, b) -> a));

        List<OrderItems> items = seats.stream().map(ss -> OrderItems.builder()
                .order(order)
                .showSeat(ss)
                .tier(ss.getTier())
                .price(ss.getTier().getPrice())               // snapshot: later price changes don't affect this order
                .attendeeName(attendeeBySeat.get(label(ss)))
                .build()).toList();
        orderItemRepository.saveAll(items);

        log.info("Order {} created from hold {} ({} seats, total {})", order.getPublicRef(), hold.holdId(), seats.size(), order.getTotal());
        return toResponse(order, items, List.of());
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(String orderRef, AuthUser viewer) {
        return toResponse(findVisible(orderRef, viewer));
    }

    /**
     * The order, if this user may see it. Someone else's order is reported as "not found" (404),
     * not "forbidden" (403), so order refs can't be probed to learn which ones exist.
     */
    @Transactional(readOnly = true)
    public Orders findVisible(String orderRef, AuthUser viewer) {
        return orderRepository.findByPublicRef(orderRef)
                .filter(o -> viewer.canAccessOrderOf(o.getUser().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRef));
    }

    /** A retried request (same Idempotency-Key / same hold) must come from the same user. */
    private static Orders ownedBy(Orders order, Long userId) {
        if (!order.getUser().getId().equals(userId)) {
            throw new ConflictException("This seat hold already belongs to another order");
        }
        return order;
    }

    /** "My Tickets": confirmed (and refunded) orders of the current user. */
    @Transactional(readOnly = true)
    public List<MyOrderResponse> myOrders(Long userId) {
        List<Orders> orders = orderRepository.findByUserAndStatusIn(userId,
                List.of(OrderStatus.CONFIRMED, OrderStatus.REFUNDED));
        if (orders.isEmpty()) {
            return List.of();
        }
        Map<Long, List<OrderItems>> itemsByOrder = orderItemRepository
                .findAllByOrderIdIn(orders.stream().map(Orders::getId).toList()).stream()
                .collect(Collectors.groupingBy(oi -> oi.getOrder().getId()));

        return orders.stream().map(o -> {
            List<OrderItems> items = itemsByOrder.getOrDefault(o.getId(), List.of());
            Event event = o.getShow().getEvent();
            String summary = items.stream()
                    .collect(Collectors.groupingBy(oi -> oi.getTier().getName(), java.util.LinkedHashMap::new, Collectors.counting()))
                    .entrySet().stream()
                    .map(e -> e.getValue() + " × " + e.getKey())
                    .collect(Collectors.joining(", "));
            return new MyOrderResponse(o.getPublicRef(), o.getStatus(), event.getSlug(), event.getTitle(),
                    event.getTintColor(), o.getShow().getStartsAt(), event.getVenue().getName(), event.getVenue().getCity(),
                    items.stream().map(oi -> label(oi.getShowSeat())).toList(), summary, o.getTotal());
        }).toList();
    }

    private OrderResponse toResponse(Orders order) {
        List<OrderItems> items = orderItemRepository.findAllByOrderIdIn(List.of(order.getId()));
        List<Tickets> tickets = order.getStatus() == OrderStatus.CONFIRMED
                ? ticketRepository.findByOrderId(order.getId())
                : List.of();
        return toResponse(order, items, tickets);
    }

    private static OrderResponse toResponse(Orders order, List<OrderItems> items, List<Tickets> tickets) {
        Shows show = order.getShow();
        Event event = show.getEvent();
        return new OrderResponse(
                order.getPublicRef(),
                order.getStatus(),
                event.getSlug(),
                event.getTitle(),
                event.getTintColor(),
                show.getStartsAt(),
                show.getDoorsOpenAt(),
                event.getVenue().getName(),
                event.getVenue().getCity(),
                items.stream()
                        .sorted(Comparator.comparing((OrderItems oi) -> oi.getShowSeat().getVenueSeat().getPosY())
                                .thenComparing(oi -> oi.getShowSeat().getVenueSeat().getPosX()))
                        .map(oi -> new OrderResponse.Item(label(oi.getShowSeat()), oi.getTier().getName(), oi.getPrice(),
                                oi.getTier().getColor(), oi.getAttendeeName()))
                        .toList(),
                order.getSubtotal(),
                order.getServiceFee(),
                order.getDiscount(),
                order.getTotal(),
                order.getCurrency(),
                order.getContactEmail(),
                order.getHoldExpiresAt(),
                order.getConfirmedAt(),
                tickets.stream()
                        .map(t -> new OrderResponse.Ticket(t.getCode(), label(t.getShowSeat()),
                                t.getOrderItem().getTier().getName(), t.getStatus()))
                        .toList());
    }

    private String newPublicRef() {
        String ref;
        do {
            StringBuilder sb = new StringBuilder("SP-");
            for (int i = 0; i < 6; i++) {
                sb.append(REF_ALPHABET.charAt(RANDOM.nextInt(REF_ALPHABET.length())));
            }
            ref = sb.toString();
        } while (orderRepository.existsByPublicRef(ref));   // 32^6 ≈ 1 billion, collisions are rare
        return ref;
    }

    static String label(ShowSeats ss) {
        return ss.getVenueSeat().getRowLabel() + ss.getVenueSeat().getSeatNumber();
    }
}
