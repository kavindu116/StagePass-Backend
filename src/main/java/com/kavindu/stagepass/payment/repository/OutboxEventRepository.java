package com.kavindu.stagepass.payment.repository;

import com.kavindu.stagepass.entity.OutboxEvents;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Transactional outbox: written in the SAME transaction as the booking, so "order confirmed"
 * and "event to send" are committed together or not at all. A relay (next phase) publishes
 * unpublished rows to Kafka -> emails, PDFs, analytics.
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvents, Long> {

    @Modifying
    @Query(value = """
            insert into outbox_events (aggregate_type, aggregate_id, event_type, payload)
            values (:aggregateType, :aggregateId, :eventType, cast(:payload as jsonb))
            """, nativeQuery = true)
    int append(@Param("aggregateType") String aggregateType,
               @Param("aggregateId") String aggregateId,
               @Param("eventType") String eventType,
               @Param("payload") String payload);
}
