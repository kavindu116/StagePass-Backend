package com.kavindu.stagepass.seat.service;



import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.entity.Enums.EventStatus;
import com.kavindu.stagepass.entity.ShowSeats;
import com.kavindu.stagepass.entity.Shows;
import com.kavindu.stagepass.entity.VenueSeats;
import com.kavindu.stagepass.event.repository.ShowRepository;
import com.kavindu.stagepass.event.repository.ShowSeatRepository;
import com.kavindu.stagepass.seat.dto.SeatMapResponse;
import com.kavindu.stagepass.seat.dto.SeatMapResponse.RowResponse;
import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatResponse;
import com.kavindu.stagepass.seat.dto.SeatMapResponse.SeatState;
import com.kavindu.stagepass.seat.hold.SeatHoldStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SeatMapService {

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final SeatHoldStore holdStore;

    /**
     * Seat status = Postgres (SOLD / BLOCKED / AVAILABLE) + Redis (is it HELD right now?).
     * 2 SQL queries + 1 Redis MGET, whatever the venue size.
     */
    public SeatMapResponse getSeatMap(Long showId) {
        Shows show = showRepository.findWithEventById(showId)
                .filter(s -> s.getEvent().getStatus() == EventStatus.PUBLISHED)
                .orElseThrow(() -> new ResourceNotFoundException("Show", showId));

        List<ShowSeats> seats = showSeatRepository.findSeatMap(showId);
        Set<Long> held = holdStore.heldAmong(showId, seats.stream().map(ShowSeats::getId).toList());

        Map<String, List<SeatResponse>> rows = new LinkedHashMap<>();   // keeps the query's row order
        for (ShowSeats ss : seats) {
            VenueSeats vs = ss.getVenueSeat();
            rows.computeIfAbsent(vs.getRowLabel(), r -> new ArrayList<>()).add(new SeatResponse(
                    ss.getId(),
                    vs.getRowLabel() + vs.getSeatNumber(),
                    vs.getRowLabel(),
                    vs.getSeatNumber(),
                    vs.getPosX(),
                    ss.getTier().getName(),
                    state(ss, held)));
        }

        return new SeatMapResponse(
                show.getId(),
                show.getEvent().getSlug(),
                show.getEvent().getMaxTicketsPerOrder(),
                rows.entrySet().stream().map(e -> new RowResponse(e.getKey(), e.getValue())).toList());
    }

    /** For the live stream endpoint: 404 unless the show exists and its event is published. */
    public void ensureShowVisible(Long showId) {
        showRepository.findWithEventById(showId)
                .filter(s -> s.getEvent().getStatus() == EventStatus.PUBLISHED)
                .orElseThrow(() -> new ResourceNotFoundException("Show", showId));
    }

    private static SeatState state(ShowSeats ss, Set<Long> held) {
        return switch (ss.getStatus()) {
            case SOLD -> SeatState.SOLD;                 // sold always wins over a stale hold
            case BLOCKED -> SeatState.BLOCKED;
            case AVAILABLE -> held.contains(ss.getId()) ? SeatState.HELD : SeatState.AVAILABLE;
        };
    }
}
