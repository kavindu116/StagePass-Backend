package com.kavindu.stagepass.seat.live;

import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;


public record SeatUpdate(Long showId, SeatState status, List<Long> seatIds) {

    public String encode() {
        return showId + "|" + status + "|" + seatIds.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    public static SeatUpdate decode(String message) {
        try {
            String[] parts = message.split("\\|", 3);
            List<Long> ids = parts[2].isBlank()
                    ? List.of()
                    : Arrays.stream(parts[2].split(",")).map(Long::valueOf).toList();
            return new SeatUpdate(Long.valueOf(parts[0]), SeatState.valueOf(parts[1]), ids);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
