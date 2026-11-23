package com.kavindu.stagepass.order.dto;

import com.kavindu.stagepass.entity.Enums.OrderStatus;
import com.kavindu.stagepass.entity.Enums.TicketStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** GET /api/orders/{orderRef} — also returned by POST /api/orders. */
public record OrderResponse(
        String orderRef,              // "SP-7K3Q9X" — the id users see
        OrderStatus status,
        String eventSlug,
        String eventTitle,
        String tintColor,
        Instant showStartsAt,
        Instant doorsOpenAt,
        String venue,
        String city,
        List<Item> items,
        BigDecimal subtotal,
        BigDecimal serviceFee,
        BigDecimal discount,
        BigDecimal total,
        String currency,
        String contactEmail,
        Instant holdExpiresAt,        // pay before this
        Instant confirmedAt,
        List<Ticket> tickets          // empty until CONFIRMED
) {

    public record Item(String seat, String tier, BigDecimal price, String color, String attendeeName) {
    }

    public record Ticket(UUID code, String seat, String tier, TicketStatus status) {
    }
}
