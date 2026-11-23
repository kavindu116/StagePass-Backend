package com.kavindu.stagepass.payment.repository;

import com.kavindu.stagepass.entity.PaymentWebhookEvents;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * The webhook "inbox". Gateways retry notifications, so the same delivery can arrive twice
 * (even at the same moment). INSERT ... ON CONFLICT DO NOTHING on UNIQUE(provider, provider_event_id)
 * is atomic: exactly one of the deliveries gets 1, every repeat gets 0 and is skipped.
 */
public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvents, Long> {

    @Modifying
    @Query(value = """
            insert into payment_webhook_events (provider, provider_event_id, payload)
            values (:provider, :eventId, cast(:payload as jsonb))
            on conflict (provider, provider_event_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("provider") String provider,
                       @Param("eventId") String eventId,
                       @Param("payload") String payload);

    @Modifying
    @Query(value = """
            update payment_webhook_events set processed_at = now()
            where provider = :provider and provider_event_id = :eventId
            """, nativeQuery = true)
    int markProcessed(@Param("provider") String provider, @Param("eventId") String eventId);
}
