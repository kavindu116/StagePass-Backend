package com.kavindu.stagepass.payment.event;

import java.util.List;

/** Published inside the confirm transaction; handled only AFTER it commits. */
public record BookingConfirmedEvent(String orderRef, Long showId, List<Long> seatIds, String holdId) {
}
