package com.kavindu.stagepass.payment.event;

import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import com.kavindu.stagepass.seat.live.SeatEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Side effects outside Postgres run only after the booking is really committed.
 * If the transaction rolled back, the seats must NOT be shown as sold — so this never runs early.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingConfirmedListener {

    private final SeatHoldStore holdStore;
    private final SeatEventPublisher seatEvents;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBookingConfirmed(BookingConfirmedEvent event) {
        try {
            // The seats are SOLD in Postgres now; the Redis hold is no longer needed.
            if (event.holdId() != null) {
                holdStore.find(event.holdId()).ifPresent(holdStore::release);
            }
        } catch (RuntimeException e) {
            log.warn("Could not release hold {} after order {}: {}", event.holdId(), event.orderRef(), e.getMessage());
        }
        seatEvents.sold(event.showId(), event.seatIds());   // every open seat map turns these seats SOLD
    }
}
