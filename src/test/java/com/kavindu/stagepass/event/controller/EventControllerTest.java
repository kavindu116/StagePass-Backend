package com.kavindu.stagepass.event.controller;

import com.kavindu.stagepass.common.exception.ResourceNotFoundException;
import com.kavindu.stagepass.common.web.PageResponse;
import com.kavindu.stagepass.config.SecurityConfig;
import com.kavindu.stagepass.entity.Enums.EventCategory;
import com.kavindu.stagepass.entity.Enums.SaleMode;
import com.kavindu.stagepass.event.dto.Availability;
import com.kavindu.stagepass.event.dto.EventFilter;
import com.kavindu.stagepass.event.dto.EventSummeryResponse;
import com.kavindu.stagepass.event.service.EventService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer slice test: only the controller, error handler, web + security config are loaded.
 * No database — the service is a Mockito mock.
 */
@WebMvcTest(EventController.class)
@Import(SecurityConfig.class)
class EventControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    EventService eventService;

    private static EventSummeryResponse jazzNight() {
        return new EventSummeryResponse(
                1L, "jazz-night", "[Jazz Night] Sessions", "JAZZ", EventCategory.CONCERT,
                "#1F5C57", null, "[Venue]", "Colombo",
                Instant.parse("2026-10-25T13:30:00Z"), new BigDecimal("3500.00"),
                SaleMode.DIRECT, Availability.AVAILABLE);
    }

    @Test
    void listEvents_returnsPage_andParsesLowercaseCategory() throws Exception {
        given(eventService.listEvents(any(), any()))
                .willReturn(new PageResponse<>(List.of(jazzNight()), 0, 20, 1, 1));

        mvc.perform(get("/api/events").param("category", "concert").param("city", "Colombo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].slug").value("jazz-night"))
                .andExpect(jsonPath("$.content[0].firstShowAt").value("2026-10-25T13:30:00Z"))
                .andExpect(jsonPath("$.content[0].availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.totalElements").value(1));

        ArgumentCaptor<EventFilter> filter = ArgumentCaptor.forClass(EventFilter.class);
        verify(eventService).listEvents(filter.capture(), any());
        assertThat(filter.getValue().category()).isEqualTo(EventCategory.CONCERT);
        assertThat(filter.getValue().city()).isEqualTo("Colombo");
    }

    @Test
    void listEvents_unknownCategory_is400() throws Exception {
        mvc.perform(get("/api/events").param("category", "banana"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void getEvent_unknownSlug_is404ProblemDetail() throws Exception {
        given(eventService.getEvent("nope")).willThrow(new ResourceNotFoundException("Event", "nope"));

        mvc.perform(get("/api/events/nope"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Event 'nope' was not found"));
    }

    @Test
    void cors_allowsTheNextJsOrigin() throws Exception {
        mvc.perform(options("/api/events")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    @Test
    void cors_rejectsOtherOrigins() throws Exception {
        mvc.perform(options("/api/events")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
