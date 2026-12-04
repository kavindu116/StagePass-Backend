package com.kavindu.stagepass.ticket.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Everything needed to print or email one order's tickets — plain data, no JPA entities. */
public record TicketBundle(
        String orderRef,
        String eventTitle,
        String tintColor,
        String showLabel,
        Instant startsAt,
        Instant doorsOpenAt,
        String venue,
        String venueAddress,
        String city,
        String contactName,
        String contactEmail,
        BigDecimal total,
        String currency,
        List<TicketView> tickets
) {
}
