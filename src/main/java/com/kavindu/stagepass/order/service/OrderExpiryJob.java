package com.kavindu.stagepass.order.service;

import com.kavindu.stagepass.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * PENDING orders whose hold ran out (plus a grace period for late webhooks) become EXPIRED.
 * Seats need no cleanup: they were never SOLD, and their Redis hold expired by itself.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderExpiryJob {

    private final OrderRepository orderRepository;

    @Value("${app.orders.expiry-grace:5m}")
    private Duration grace;

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    @Transactional
    public void expireAbandonedOrders() {
        int expired = orderRepository.expirePendingBefore(Instant.now().minus(grace));
        if (expired > 0) {
            log.info("Expired {} abandoned order(s)", expired);
        }
    }
}
