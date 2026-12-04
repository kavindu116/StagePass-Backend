package com.kavindu.stagepass.common.exception;

import java.time.Instant;

/** Second scan of the same ticket. Mapped to HTTP 409 with the time of the first scan. */
public class TicketAlreadyUsedException extends RuntimeException {

    private final String seat;
    private final Instant usedAt;

    public TicketAlreadyUsedException(String seat, Instant usedAt) {
        super("Ticket for seat " + seat + " was already used");
        this.seat = seat;
        this.usedAt = usedAt;
    }

    public String getSeat() {
        return seat;
    }

    public Instant getUsedAt() {
        return usedAt;
    }
}
