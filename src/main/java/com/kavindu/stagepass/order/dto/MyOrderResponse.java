package com.kavindu.stagepass.order.dto;

import com.kavindu.stagepass.entity.Enums.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** One row on "My Tickets" — GET /api/me/orders */
public record MyOrderResponse(
        String orderRef,
        OrderStatus status,
        String eventSlug,
        String eventTitle,
        String tintColor,
        Instant showStartsAt,
        String venue,
        String city,
        List<String> seats,      // ["C7", "C8"]
        String seatSummary,      // "2 × Gold"
        BigDecimal total
) {
}
