package com.kavindu.stagepass.ticket.token;

import java.util.UUID;

/** What a ticket QR proves: "ticket #id (code) for seat X at show Y". */
public record TicketClaims(Long ticketId, UUID code, Long showId, String seat) {
}
