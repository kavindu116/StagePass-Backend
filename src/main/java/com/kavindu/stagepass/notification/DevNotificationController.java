package com.kavindu.stagepass.notification;

import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.common.util.Json;
import com.kavindu.stagepass.order.repository.OrderRepository;
import com.kavindu.stagepass.payment.repository.OutboxEventRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * DEV ONLY: put a fresh "booking.confirmed" event in the outbox for an existing order, so the whole
 * pipeline (outbox -> relay -> Kafka -> consumer -> email) can be replayed without booking again.
 */
@Profile("dev")
@RestController
@RequestMapping("/api/dev/orders")
@RequiredArgsConstructor
@Tag(name = "Dev: notifications")
public class DevNotificationController {

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outbox;

    @PostMapping("/{orderRef}/resend-tickets")
    @Transactional
    @Operation(summary = "Replay the booking.confirmed event (emails the tickets again via Kafka)")
    public ResponseEntity<Map<String, String>> resend(@PathVariable String orderRef) {
        var order = orderRepository.findByPublicRef(orderRef)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRef));
        outbox.append("ORDER", order.getPublicRef(), TicketEmailListener.BOOKING_CONFIRMED,
                Json.of(Map.of("orderRef", order.getPublicRef(), "replay", true)));
        return ResponseEntity.accepted().body(Map.of("status", "queued", "orderRef", orderRef));
    }
}
