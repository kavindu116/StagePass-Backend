package com.kavindu.stagepass.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Transactional outbox relay: moves committed outbox_events rows to Kafka.
 *
 * Why not send to Kafka straight from PaymentService? Because "DB commit" and "Kafka send" can't be one
 * atomic step. Send first and the DB rolls back -> email for a booking that doesn't exist. Commit first and
 * the app crashes -> booking with no email. With the outbox the event is part of the booking transaction,
 * and this relay keeps retrying until Kafka has it.
 *
 * Guarantees:
 *  - at-least-once: if the app dies after Kafka accepted a record but before published_at is saved, the row is
 *    sent again. Consumers skip duplicates by eventId (processed_messages).
 *  - several app instances can run this: FOR UPDATE SKIP LOCKED gives each one different rows.
 *  - order: rows go out in id order; on the first failure the batch stops, so nothing overtakes it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private static final String SELECT_BATCH = """
            select id, aggregate_id, event_type, payload::text as payload, attempts
            from outbox_events
            where published_at is null
            order by id
            limit ?
            for update skip locked
            """;

    private static final RowMapper<OutboxRow> ROW = (rs, i) -> new OutboxRow(
            rs.getLong("id"), rs.getString("aggregate_id"), rs.getString("event_type"),
            rs.getString("payload"), rs.getInt("attempts"));

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxRelayProperties props;

    @Value("${app.kafka.topics.bookings}")
    private String topic;

    /** In-memory back-off while Kafka is unreachable, so the log isn't flooded once a second. */
    private long pausedUntil = 0;
    private int consecutiveFailures = 0;

    @Scheduled(fixedDelayString = "${app.outbox.relay.poll-interval-ms:1000}", initialDelay = 5_000)
    public void relay() {
        if (!props.enabled() || System.currentTimeMillis() < pausedUntil) {
            return;
        }
        BatchResult result;
        do {
            result = tx.execute(status -> publishBatch());
        } while (result != null && !result.failed() && result.published() == props.batchSize());
    }

    BatchResult publishBatch() {
        List<OutboxRow> rows = jdbc.query(SELECT_BATCH, ROW, props.batchSize());
        int published = 0;
        for (OutboxRow row : rows) {
            try {
                kafka.send(toRecord(row)).get(props.sendTimeoutMs(), TimeUnit.MILLISECONDS);
                jdbc.update("update outbox_events set published_at = now(), last_error = null where id = ?", row.id());
                published++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new BatchResult(published, true);
            } catch (ExecutionException | TimeoutException | RuntimeException e) {
                onFailure(row, e);
                return new BatchResult(published, true);     // stop here: later events must not overtake this one
            }
        }
        if (published > 0) {
            log.info("Outbox: published {} event(s) to {}", published, topic);
        }
        consecutiveFailures = 0;
        return new BatchResult(published, false);
    }

    private ProducerRecord<String, String> toRecord(OutboxRow row) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, row.aggregateId(), row.payload());
        record.headers().add(EventHeaders.EVENT_ID, String.valueOf(row.id()).getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.EVENT_TYPE, row.eventType().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    private void onFailure(OutboxRow row, Exception e) {
        Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
        String message = cause.getClass().getSimpleName() + ": " + cause.getMessage();
        jdbc.update("update outbox_events set attempts = attempts + 1, last_error = ? where id = ?",
                message.substring(0, Math.min(500, message.length())), row.id());

        consecutiveFailures++;
        long backoff = Math.min(props.maxBackoffMs(), 1_000L << Math.min(consecutiveFailures, 15));
        pausedUntil = System.currentTimeMillis() + backoff;
        log.warn("Outbox: could not publish event {} ({}, attempt {}) - is Kafka running? Retrying in {}s. {}",
                row.id(), row.eventType(), row.attempts() + 1, backoff / 1000, message);
    }

    record OutboxRow(long id, String aggregateId, String eventType, String payload, int attempts) {
    }

    record BatchResult(int published, boolean failed) {
    }
}
