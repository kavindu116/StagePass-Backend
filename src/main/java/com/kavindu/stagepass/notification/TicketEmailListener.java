package com.kavindu.stagepass.notification;

import com.kavindu.stagepass.messaging.EventHeaders;
import com.kavindu.stagepass.messaging.ProcessedMessages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer: "booking.confirmed" -> email the e-tickets.
 *
 * Runs in its own consumer group, so more consumers (SMS, analytics, ...) can read the same topic
 * independently later. Errors are retried by KafkaConfig's error handler, then dead-lettered.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketEmailListener {

    static final String CONSUMER = "ticket-mailer";
    static final String BOOKING_CONFIRMED = "booking.confirmed";

    private final ProcessedMessages processed;
    private final TicketMailer mailer;

    @KafkaListener(
            id = CONSUMER,
            groupId = "stagepass-" + CONSUMER,
            topics = "${app.kafka.topics.bookings}",
            autoStartup = "${app.kafka.listeners-enabled:true}")
    public void onBookingEvent(ConsumerRecord<String, String> record) {
        String type = EventHeaders.read(record, EventHeaders.EVENT_TYPE);
        String eventId = EventHeaders.read(record, EventHeaders.EVENT_ID);
        if (!BOOKING_CONFIRMED.equals(type)) {
            return;                                   // not for us
        }
        if (eventId == null) {
            throw new IllegalArgumentException("Event without " + EventHeaders.EVENT_ID + " header (key " + record.key() + ")");
        }
        if (processed.isProcessed(CONSUMER, eventId)) {
            log.info("Event {} for order {} already handled - skipping redelivery", eventId, record.key());
            return;
        }

        mailer.sendTickets(record.key());             // key = order ref
        processed.markProcessed(CONSUMER, eventId);
        // A crash between these two lines means one duplicate email on restart - acceptable (at-least-once).
        // The opposite order could lose the email forever.
    }
}
