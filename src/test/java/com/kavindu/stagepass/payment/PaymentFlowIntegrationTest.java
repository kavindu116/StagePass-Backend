package com.kavindu.stagepass.payment;

import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.order.dto.CreateOrderRequest;
import com.kavindu.stagepass.order.dto.OrderResponse;
import com.kavindu.stagepass.order.service.OrderService;
import com.kavindu.stagepass.payment.payhere.PayHereNotification;
import com.kavindu.stagepass.payment.payhere.PayHereSigner;
import com.kavindu.stagepass.payment.service.PaymentService;
import com.kavindu.stagepass.payment.service.WebhookResult;
import com.kavindu.stagepass.seat.dto.HoldRequest;
import com.kavindu.stagepass.seat.dto.HoldResponse;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import com.kavindu.stagepass.seat.service.HoldService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The whole booking path against REAL Postgres + Redis (Docker): hold -> order -> PayHere notification.
 * Proves the database guarantees, not just the happy path. Needs Docker running.
 */
@Testcontainers
@SpringBootTest(properties = {
        "DB_PASSWORD=unused",                      // real connection comes from @ServiceConnection
        "app.payhere.mode=SIMULATOR",
        "app.payhere.merchant-id=1211149",
        "app.payhere.merchant-secret=testsecret",
        // no Kafka in this test: the outbox rows are checked directly (BookingNotificationsIntegrationTest covers Kafka)
        "app.outbox.relay.enabled=false",
        "app.kafka.listeners-enabled=false",
        "spring.kafka.admin.auto-create=false"
})
class PaymentFlowIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Autowired HoldService holdService;
    @Autowired OrderService orderService;
    @Autowired PaymentService paymentService;
    @Autowired SeatHoldStore holdStore;
    @Autowired PayHereSigner signer;
    @Autowired JdbcTemplate jdbc;

    Long showId;

    @BeforeEach
    void findShow() {
        showId = jdbc.queryForObject("""
                select sh.id from shows sh join events e on e.id = sh.event_id
                where e.slug = 'artist-live-colombo' and sh.label = 'Night 2'""", Long.class);
    }

    @Test
    void paidOrder_soldSeats_ticket_payment_outbox_allCommittedTogether() {
        OrderResponse order = orderFor(seat("F", 1));

        WebhookResult result = paymentService.handlePayHereNotification(paid(order, "PH-1001"));

        assertThat(result).isEqualTo(WebhookResult.CONFIRMED);
        assertThat(orderService.getOrder(order.orderRef()).status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(orderService.getOrder(order.orderRef()).tickets()).hasSize(1);
        assertThat(seatStatus(seat("F", 1))).isEqualTo("SOLD");
        assertThat(count("select count(*) from payments p join orders o on o.id = p.order_id where o.public_ref = ? and p.status = 'SUCCEEDED'", order.orderRef())).isEqualTo(1);
        assertThat(count("select count(*) from outbox_events where aggregate_id = ? and event_type = 'booking.confirmed'", order.orderRef())).isEqualTo(1);
    }

    @Test
    void sameNotificationTwice_isProcessedOnce() {
        OrderResponse order = orderFor(seat("F", 2));
        PayHereNotification notification = paid(order, "PH-2002");

        assertThat(paymentService.handlePayHereNotification(notification)).isEqualTo(WebhookResult.CONFIRMED);
        assertThat(paymentService.handlePayHereNotification(notification)).isEqualTo(WebhookResult.DUPLICATE);

        assertThat(count("select count(*) from tickets t join orders o on o.id = t.order_id where o.public_ref = ?", order.orderRef())).isEqualTo(1);
        assertThat(count("select count(*) from payments p join orders o on o.id = p.order_id where o.public_ref = ?", order.orderRef())).isEqualTo(1);
    }

    @Test
    void forgedNotification_isRejected_andChangesNothing() {
        OrderResponse order = orderFor(seat("F", 3));
        PayHereNotification genuine = paid(order, "PH-3003");
        LinkedMultiValueMap<String, String> forged = new LinkedMultiValueMap<>();
        genuine.raw().forEach(forged::add);
        forged.set("payhere_amount", "1.00");                                // attacker pays 1 rupee

        assertThatThrownBy(() -> paymentService.handlePayHereNotification(PayHereNotification.from(forged)))
                .isInstanceOf(InvalidSignatureException.class);
        assertThat(orderService.getOrder(order.orderRef()).status()).isEqualTo(OrderStatus.PENDING);
        assertThat(seatStatus(seat("F", 3))).isEqualTo("AVAILABLE");
    }

    /**
     * The nightmare case: A's hold expired, B held the same seat, and BOTH paid.
     * Their notifications arrive at the same moment. Exactly one gets the seat; the other is
     * flagged for a refund. Never two tickets for one seat.
     */
    @Test
    void twoPaidOrdersForTheSameSeat_oneWins_oneNeedsRefund() throws Exception {
        Long contested = seat("G", 5);
        OrderResponse a = orderFor(contested);
        holdStore.find(holdIdOf(a)).ifPresent(holdStore::release);     // simulate A's hold expiring
        OrderResponse b = orderFor(contested);                          // B holds + orders the same seat

        List<WebhookResult> results = race(
                () -> paymentService.handlePayHereNotification(paid(a, "PH-A")),
                () -> paymentService.handlePayHereNotification(paid(b, "PH-B")));

        assertThat(results).containsExactlyInAnyOrder(WebhookResult.CONFIRMED, WebhookResult.PAID_BUT_SEATS_GONE);
        assertThat(seatStatus(contested)).isEqualTo("SOLD");
        assertThat(count("select count(*) from tickets where show_seat_id = ?", contested)).isEqualTo(1);
        assertThat(List.of(orderService.getOrder(a.orderRef()).status(), orderService.getOrder(b.orderRef()).status()))
                .containsExactlyInAnyOrder(OrderStatus.CONFIRMED, OrderStatus.FAILED);
    }

    // ---------------------------------------------------------------- helpers

    private OrderResponse orderFor(Long seatId) {
        HoldResponse hold = holdService.hold(new HoldRequest(showId, List.of(seatId)));
        return orderService.createOrder(new CreateOrderRequest(hold.holdId(),
                new CreateOrderRequest.Contact("Test User", "test@example.com", null), null), null);
    }

    private String holdIdOf(OrderResponse order) {
        return jdbc.queryForObject("select hold_id from orders where public_ref = ?", String.class, order.orderRef());
    }

    /** A notification exactly as PayHere would send it, signed with the merchant secret. */
    private PayHereNotification paid(OrderResponse order, String paymentId) {
        String amount = PayHereSigner.formatAmount(order.total());
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("merchant_id", "1211149");
        form.add("order_id", order.orderRef());
        form.add("payment_id", paymentId);
        form.add("payhere_amount", amount);
        form.add("payhere_currency", "LKR");
        form.add("status_code", "2");
        form.add("md5sig", signer.notificationSignature(order.orderRef(), amount, "LKR", "2"));
        form.add("method", "VISA");
        form.add("card_no", "************4242");
        return PayHereNotification.from(form);
    }

    private Long seat(String row, int number) {
        return jdbc.queryForObject("""
                select ss.id from show_seats ss join venue_seats vs on vs.id = ss.venue_seat_id
                where ss.show_id = ? and vs.row_label = ? and vs.seat_number = ?""", Long.class, showId, row, number);
    }

    private String seatStatus(Long seatId) {
        return jdbc.queryForObject("select status from show_seats where id = ?", String.class, seatId);
    }

    private long count(String sql, Object arg) {
        Long n = jdbc.queryForObject(sql, Long.class, arg);
        return n == null ? 0 : n;
    }

    @SafeVarargs
    private static <T> List<T> race(Callable<T>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return task.call();
                }));
            }
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) results.add(f.get());
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
