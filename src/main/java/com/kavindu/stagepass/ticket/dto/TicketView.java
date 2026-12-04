package com.kavindu.stagepass.ticket.dto;

import com.kavindu.stagepass.entity.Enums.TicketStatus;

import java.math.BigDecimal;
import java.util.UUID;

/** One printable ticket. qrToken is the signed JWT that goes inside the QR code. */
public record TicketView(
        UUID code,
        String seat,
        String section,
        String tier,
        String tierColor,
        String attendeeName,
        BigDecimal price,
        TicketStatus status,
        String qrToken
) {
}
