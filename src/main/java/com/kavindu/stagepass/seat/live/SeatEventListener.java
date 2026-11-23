package com.kavindu.stagepass.seat.live;


import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;


@Slf4j
@Component
@RequiredArgsConstructor
public class SeatEventListener implements MessageListener {

    private final SeatStreamRegistry registry;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        String body = new String(message.getBody(), StandardCharsets.UTF_8);

        if (SeatEventPublisher.CHANNEL.equals(channel)) {
            SeatUpdate update = SeatUpdate.decode(body);
            if (update != null) {
                registry.broadcast(update);
            }
            return;
        }

        if (channel.endsWith(":expired")) {
            SeatHoldStore.SeatKey key = SeatHoldStore.parseSeatKey(body);   // ignores hold-record keys etc.
            if (key != null) {
                registry.broadcast(new SeatUpdate(key.showId(), SeatState.AVAILABLE, List.of(key.seatId())));
            }
        }
    }
}
