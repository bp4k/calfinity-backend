package net.bp4k.locationlens.controller;

import java.time.Instant;
import java.util.List;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.*;
import net.bp4k.locationlens.repository.*;
import net.bp4k.locationlens.service.EventOccurrenceSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OccurrenceControllerTest {
    @Autowired MockMvc mvc;
    @Autowired CalendarRepository calendars;
    @Autowired CalendarMembershipRepository memberships;
    @MockitoBean EventOccurrenceSource source;
    private String id;
    private String path;
    private final Instant start = Instant.parse("2026-11-01T00:00:00Z");
    private final Instant end = Instant.parse("2026-12-01T00:00:00Z");

    @BeforeEach void setUp() {
        CalendarEntity calendar = calendars.saveAndFlush(new CalendarEntity("display-owner", "Display", CalendarType.GROUP, "#225e50"));
        id = calendar.getId();
        path = "/api/v1/calendars/" + id + "/occurrences";
        memberships.saveAndFlush(new CalendarMembershipEntity(calendar, "display-viewer", CalendarRole.VIEWER));
    }

    private EventOccurrenceResponse occurrence(String eventId, String from, String until, boolean allDay) {
        return new EventOccurrenceResponse(eventId, id, eventId, null, null,
                Instant.parse(from), Instant.parse(until), allDay, CalendarSystem.GREGORIAN, null);
    }

    @Test void returnsSortedOverlapsAndSeparateRecurringOccurrences() throws Exception {
        when(source.findOccurrences(id, start, end)).thenReturn(List.of(
                occurrence("series", "2026-11-20T00:00:00Z", "2026-11-21T00:00:00Z", true),
                occurrence("end-edge", "2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", true),
                occurrence("overlap", "2026-10-31T23:00:00Z", "2026-11-01T01:00:00Z", false),
                occurrence("start-edge", "2026-10-31T00:00:00Z", "2026-11-01T00:00:00Z", true),
                occurrence("series", "2026-11-13T00:00:00Z", "2026-11-14T00:00:00Z", true)));
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject("display-viewer")))
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].eventId").value("overlap"))
                .andExpect(jsonPath("$[1].gregorianStart").value("2026-11-13T00:00:00Z"))
                .andExpect(jsonPath("$[2].eventId").value("series"))
                .andExpect(jsonPath("$[2].allDay").value(true));
    }

    @Test void emptyCalendarReturnsEmptyArray() throws Exception {
        when(source.findOccurrences(id, start, end)).thenReturn(List.of());
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject("display-owner")))
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test void exportsCalendarWithExistingAccessAndRangeChecks() throws Exception {
        when(source.findOccurrences(id, start, end)).thenReturn(List.of(
                occurrence("holiday", "2026-11-13T00:00:00Z", "2026-11-14T00:00:00Z", true)));
        mvc.perform(get("/api/v1/calendars/" + id + "/calendar.ics")
                .with(jwt().jwt(token -> token.subject("display-viewer")))
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/calendar"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("DTSTART;VALUE=DATE:20261113")));
    }

    @Test void calendarExportRejectsAnonymousUsers() throws Exception {
        mvc.perform(get("/api/v1/calendars/" + id + "/calendar.ics")
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(source);
    }

    @Test void rejectsUnauthenticatedAndUnauthorizedRequests() throws Exception {
        mvc.perform(get(path).param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject("outsider")))
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(source);
    }

    @Test void rejectsReversedAndExcessiveRanges() throws Exception {
        for (String until : List.of(start.toString(), "2026-10-01T00:00:00Z", "2027-11-02T00:00:00Z")) {
            mvc.perform(get(path).with(jwt().jwt(token -> token.subject("display-owner")))
                    .param("start", start.toString()).param("end", until))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        }
        verifyNoInteractions(source);
    }

    @Test void requiresValidTimestampParameters() throws Exception {
        mvc.perform(get(path).with(jwt()).param("start", "not-a-date").param("end", end.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        mvc.perform(get(path).with(jwt()).param("start", start.toString()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(source);
    }

    @Test void rejectsOutOfCalendarRangeInstantsWithoutServerError() throws Exception {
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject("display-owner")))
                .param("start", "+1000000000-01-01T00:00:00Z")
                .param("end", "+1000000000-02-01T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
        verifyNoInteractions(source);
    }

    @Test void deletedCalendarIsNotVisible() throws Exception {
        CalendarEntity calendar = calendars.findById(id).orElseThrow();
        calendar.setDeletedAt(Instant.now());
        calendars.saveAndFlush(calendar);
        mvc.perform(get(path).with(jwt().jwt(token -> token.subject("display-owner")))
                .param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(source);
    }
}
