package com.kavindu.stagepass.ticket.dto;

import java.time.Instant;
import java.util.UUID;

/** What the gate scanner shows after a successful scan. */
public record CheckInResponse(
        String result,            // "ADMITTED"
        UUID code,
        String orderRef,
        String eventTitle,
        String showLabel,
        String seat,
        String tier,
        String attendeeName,
        Instant checkedInAt
) {
}
