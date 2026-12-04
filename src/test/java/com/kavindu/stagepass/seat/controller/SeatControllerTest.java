package com.kavindu.stagepass.seat.controller;

import com.kavindu.stagepass.common.exception.SeatUnavailableException;
import com.kavindu.stagepass.config.SecurityConfig;
import com.kavindu.stagepass.seat.dto.HoldResponse;
import com.kavindu.stagepass.seat.live.SeatStreamRegistry;
import com.kavindu.stagepass.seat.service.HoldService;
import com.kavindu.stagepass.seat.service.SeatMapService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SeatController.class)
@Import(SecurityConfig.class)
class SeatControllerTest {

    private static final String HOLD_ID = "7b1f4f0e-2c55-4e8e-9d55-6f1d2c0b9a11";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    HoldService holdService;

    @MockitoBean
    SeatMapService seatMapService;

    @MockitoBean
    SeatStreamRegistry seatStreamRegistry;

    @Test
    void hold_success_is201WithLocation() throws Exception {
        given(holdService.hold(any())).willReturn(new HoldResponse(
                HOLD_ID, 1L, "artist-live-colombo", Instant.parse("2026-12-01T10:10:00Z"),
                List.of(new HoldResponse.HeldSeat(35L, "C7", "Gold", new BigDecimal("8000.00"), "#B4A9FF")),
                new BigDecimal("8000.00")));

        mvc.perform(post("/api/holds").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":1,\"seatIds\":[35]}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/holds/" + HOLD_ID))
                .andExpect(jsonPath("$.seats[0].label").value("C7"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-01T10:10:00Z"));
    }

    @Test
    void hold_seatTaken_is409WithSeatList() throws Exception {
        given(holdService.hold(any())).willThrow(new SeatUnavailableException(List.of("C7")));

        mvc.perform(post("/api/holds").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":1,\"seatIds\":[35]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Seat unavailable"))
                .andExpect(jsonPath("$.seats[0]").value("C7"));
    }

    @Test
    void hold_emptySeatList_is400_andServiceNotCalled() throws Exception {
        mvc.perform(post("/api/holds").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":1,\"seatIds\":[]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(holdService);
    }

    @Test
    void getHold_invalidId_is400() throws Exception {
        mvc.perform(get("/api/holds/not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void release_is204() throws Exception {
        mvc.perform(delete("/api/holds/" + HOLD_ID))
                .andExpect(status().isNoContent());
    }
}
