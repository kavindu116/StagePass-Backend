package com.kavindu.stagepass.messaging;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Consumer-side de-duplication ("idempotent consumer"). Kafka + the outbox relay are at-least-once,
 * so the same event may arrive twice; each consumer remembers which event ids it already handled.
 */
@Repository
@RequiredArgsConstructor
public class ProcessedMessages {

    private final JdbcTemplate jdbc;

    public boolean isProcessed(String consumer, String messageId) {
        Boolean exists = jdbc.queryForObject(
                "select exists(select 1 from processed_messages where consumer = ? and message_id = ?)",
                Boolean.class, consumer, messageId);
        return Boolean.TRUE.equals(exists);
    }

    /** @return false if another delivery already marked it (lost the race) */
    public boolean markProcessed(String consumer, String messageId) {
        return jdbc.update("""
                insert into processed_messages (consumer, message_id) values (?, ?)
                on conflict do nothing
                """, consumer, messageId) == 1;
    }
}
