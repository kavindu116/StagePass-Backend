package com.kavindu.stagepass.seat.live;

import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class SeatEventPublisher {

    public static final String CHANNEL = "stagepass:seat-updates";

    private final StringRedisTemplate redis;

    public void held(Long showId, List<Long> seatIds) {
        publish(new SeatUpdate(showId, SeatState.HELD, seatIds));
    }

    public void released(Long showId, List<Long> seatIds) {
        publish(new SeatUpdate(showId, SeatState.AVAILABLE, seatIds));
    }
    public void sold(Long showId, List<Long> seatIds) {
        publish(new SeatUpdate(showId, SeatState.SOLD, seatIds));
    }


    private void publish(SeatUpdate update) {
        if (update.seatIds().isEmpty()) {
            return;
        }
        try {
            redis.convertAndSend(CHANNEL, update.encode());
        } catch (RuntimeException e) {
            // The hold itself already succeeded; a missed live update is fixed by the client's re-sync.
            log.warn("Could not publish seat update {}: {}", update.encode(), e.getMessage());
        }
    }
}

