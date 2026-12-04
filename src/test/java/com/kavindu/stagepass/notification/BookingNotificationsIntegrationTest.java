package com.kavindu.stagepass.notification;

import com.kavindu.stagepass.common.exception.InvalidSignatureException;
import com.kavindu.stagepass.common.exception.TicketAlreadyUsedException;
import com.kavindu.stagepass.order.dto.CreateOrderRequest;
import com.kavindu.stagepass.order.dto.OrderResponse;
import com.kavindu.stagepass.order.service.OrderService;
import com.kavindu.stagepass.payment.payhere.PayHereNotification;
import com.kavindu.stagepass.payment.payhere.PayHereSigner;
import com.kavindu.stagepass.payment.service.PaymentService;
import com.kavindu.stagepass.payment.service.WebhookResult;
import com.kavindu.stagepass.seat.dto.HoldRequest;
import com.kavindu.stagepass.seat.dto.HoldResponse;
import com.kavindu.stagepass.seat.service.HoldService;
import com.kavindu.stagepass.ticket.dto.CheckInRequest;
import com.kavindu.stagepass.ticket.service.CheckInService;
import com.kavindu.stagepass.ticket.service.TicketBundleService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 4 end to end on real Postgres + Redis + Kafka (Docker):
 * payment -> outbox row -> relay -> Kafka -> consumer -> email with PDF; then gate check-in.
 * Only the SMTP server is mocked.
 */
@Testcontainers
@SpringBootTest(properties = {
        "DB_PASSWORD=unused",
        "app.payhere.mode=SIMULATOR",
        "app.payhere.merchant-id=1211149",
        "app.payhere.merchant-secret=testsecret",
        "app.outbox.relay.poll-interval-ms=200"
})
class BookingNotificationsIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:4.1.0");

    @MockitoBean JavaMailSender mailSender;

    @Autowired HoldService holdService;
    @Autowired OrderService orderService;
    @Autowired PaymentService paymentService;
    @Autowired PayHereSigner signer;
    @Autowired TicketBundleService bundles;
    @Autowired CheckInService checkInService;
    @Autowired JdbcTemplate jdbc;

    Long showId;

    @BeforeEach
    void setUp() {
        showId = jdbc.queryForObject("""
                select sh.id from shows sh join events e on e.id = sh.event_id
                where e.slug = 'artist-live-colombo' and sh.label = 'Night 2'""", Long.class);
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
    }

    @Test
    void confirmedBooking_isEmailedOnce_viaOutboxAndKafka() throws Exception {
        OrderResponse order = paidOrder(seat("H", 1), seat("H", 2));

        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(30_000)).send(mail.capture());
        assertThat(mail.getValue().getSubject()).contains(order.orderRef());
        assertThat(mail.getValue().getAllRecipients()[0].toString()).isEqualTo("test@example.com");

        await().atMost(Duration.ofSeconds(10)).until(() ->
                count("select count(*) from processed_messages where consumer = 'ticket-mailer'") == 1);
        assertThat(count("select count(*) from outbox_events where published_at is null")).isZero();

        // Simulate "app crashed after Kafka got the record but before published_at was saved":
        // the relay sends the SAME event again, the consumer must skip it.
        jdbc.update("update outbox_events set published_at = null where aggregate_id = ?", order.orderRef());
        await().atMost(Duration.ofSeconds(10)).until(() ->
                count("select count(*) from outbox_events where published_at is null") == 0);
        verify(mailSender, after(3_000).times(1)).send(any(MimeMessage.class));
    }

    @Test
    void sameTicketScannedAtTenGates_isAdmittedExactlyOnce() throws Exception {
        OrderResponse order = paidOrder(seat("H", 5));
        String token = bundles.forOrder(order.orderRef()).tickets().get(0).qrToken();

        List<String> results = race(10, () -> {
            try {
                return checkInService.checkIn(new CheckInRequest(token, showId)).result();
            } catch (TicketAlreadyUsedException e) {
                return "ALREADY_USED";
            }
        });

        assertThat(results).filteredOn("ADMITTED"::equals).hasSize(1);
        assertThat(results).filteredOn("ALREADY_USED"::equals).hasSize(9);
    }

    @Test
    void forgedQr_andWrongShow_areRejected() {
        OrderResponse order = paidOrder(seat("H", 7));
        String token = bundles.forOrder(order.orderRef()).tickets().get(0).qrToken();
        String forged = token.substring(0, token.length() - 3) + (token.endsWith("AAA") ? "BBB" : "AAA");

        assertThatThrownBy(() -> checkInService.checkIn(new CheckInRequest(forged, showId)))
                .isInstanceOf(InvalidSignatureException.class);
        assertThatThrownBy(() -> checkInService.checkIn(new CheckInRequest(token, showId + 1000)))
                .hasMessageContaining("different show");
    }

    // ---------------------------------------------------------------- helpers

    private OrderResponse paidOrder(Long... seatIds) {
        HoldResponse hold = holdService.hold(new HoldRequest(showId, List.of(seatIds)));
        OrderResponse order = orderService.createOrder(new CreateOrderRequest(hold.holdId(),
                new CreateOrderRequest.Contact("Test User", "test@example.com", null), null), null);

        String amount = PayHereSigner.formatAmount(order.total());
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("merchant_id", "1211149");
        form.add("order_id", order.orderRef());
        form.add("payment_id", "PH-" + order.orderRef());
        form.add("payhere_amount", amount);
        form.add("payhere_currency", "LKR");
        form.add("status_code", "2");
        form.add("md5sig", signer.notificationSignature(order.orderRef(), amount, "LKR", "2"));
        form.add("method", "VISA");
        form.add("card_no", "************4242");
        assertThat(paymentService.handlePayHereNotification(PayHereNotification.from(form))).isEqualTo(WebhookResult.CONFIRMED);
        return order;
    }

    private Long seat(String row, int number) {
        return jdbc.queryForObject("""
                select ss.id from show_seats ss join venue_seats vs on vs.id = ss.venue_seat_id
                where ss.show_id = ? and vs.row_label = ? and vs.seat_number = ?""", Long.class, showId, row, number);
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    private static <T> List<T> race(int threads, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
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
