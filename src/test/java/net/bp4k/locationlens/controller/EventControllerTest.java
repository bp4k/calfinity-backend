package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.enums.EventStatus;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.EventRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EventControllerTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired CalendarRepository calendars;
    @Autowired CalendarMembershipRepository memberships;
    @Autowired EventRepository events;
    CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        calendar = calendars.saveAndFlush(new CalendarEntity("owner", "Events", CalendarType.GROUP, "#4285F4"));
    }

    Map<String, Object> input() {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("calendarId", calendar.getId());
        request.put("title", "  Team meeting  ");
        request.put("description", "Project discussion");
        request.put("location", " Library ");
        request.put("allDay", false);
        request.put("timeZone", "America/New_York");
        request.put("sourceSystem", "GREGORIAN");
        request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30, "time", "09:00:00"));
        request.put("sourceEnd", Map.of("year", 2026, "month", 11, "day", 30, "time", "10:00:00"));
        return request;
    }

    JsonNode create(String user, Map<String, Object> request) throws Exception {
        var result = mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn().getResponse();
        return mapper.readTree(result.getContentAsString());
    }

    @Test
    void authenticationRequiredForCreateAndReads() throws Exception {
        mvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(input()))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/events/missing")).andExpect(status().isUnauthorized());
    }

    @Test
    void createsPersistsReadsAndDisplaysTimedEvent() throws Exception {
        Map<String, Object> request = input();
        request.put("createdByUserId", "another-user");
        JsonNode saved = create("owner", request);
        String id = saved.get("id").asText();
        assertEquals("Team meeting", saved.get("title").asText());
        assertEquals("Library", saved.get("location").asText());
        assertEquals(0, saved.get("version").asLong());
        assertEquals("owner", events.findById(id).orElseThrow().getCreatedByUserId());
        mvc.perform(get("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sourceStart.year").value(2026));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].eventId").value(id))
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-11-30T14:00:00Z"));
    }

    @Test
    void createsDateOnlyAllDayEventWithExclusiveEnd() throws Exception {
        Map<String, Object> request = input();
        request.put("allDay", true);
        request.remove("timeZone");
        request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30));
        request.put("sourceEnd", Map.of("year", 2026, "month", 12, "day", 2));
        JsonNode saved = create("owner", request);
        assertTrue(saved.get("allDay").asBoolean());
        assertTrue(saved.get("sourceStart").get("time").isNull());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-03T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].gregorianEnd").value("2026-12-02T00:00:00Z"));
        request.remove("sourceEnd");
        assertTrue(create("owner", request).get("sourceEnd").isNull());
    }

    @Test
    void acceptsTimedEventWithoutEnd() throws Exception {
        Map<String, Object> request = input();
        request.remove("sourceEnd");
        assertTrue(create("owner", request).get("sourceEnd").isNull());
    }

    @ParameterizedTest
    @CsvSource({"EDITOR,true,true", "VIEWER,false,true", "PENDING,false,false", "REMOVED,false,false", "STRANGER,false,false"})
    void currentMembershipControlsCreateAndRead(String role, boolean write, boolean read) throws Exception {
        JsonNode saved = create("owner", input());
        if (!role.equals("STRANGER")) {
            var membership = new CalendarMembershipEntity(calendar, "member",
                    role.equals("EDITOR") ? CalendarRole.EDITOR : CalendarRole.VIEWER,
                    role.equals("PENDING") ? MembershipStatus.PENDING : MembershipStatus.ACTIVE);
            if (role.equals("REMOVED")) membership.setDeletedAt(Instant.now());
            memberships.saveAndFlush(membership);
        }
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("member")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(input())))
                .andExpect(status().is(write ? 201 : 403));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")
                .with(jwt().jwt(token -> token.subject("member"))))
                .andExpect(status().is(read ? 200 : 403));
        mvc.perform(get("/api/v1/events/" + saved.get("id").asText())
                .with(jwt().jwt(token -> token.subject("member"))))
                .andExpect(status().is(read ? 200 : 403));
    }

    @Test
    void listIsCalendarScopedAndExcludesDeletedEventsAndCalendars() throws Exception {
        var other = calendars.saveAndFlush(new CalendarEntity("owner", "Other", CalendarType.GROUP, "#4285F4"));
        var otherRequest = input();
        otherRequest.put("calendarId", other.getId());
        create("owner", otherRequest);
        JsonNode saved = create("owner", input());
        var event = events.findById(saved.get("id").asText()).orElseThrow();
        event.setStatus(EventStatus.DELETED);
        events.saveAndFlush(event);
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/events/" + event.getId()).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
        calendar.setDeletedAt(Instant.now());
        calendars.saveAndFlush(calendar);
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(input())))
                .andExpect(status().isNotFound());
    }

    @Test
    void emptyAndMissingCalendarsReturnExpectedStatuses() throws Exception {
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/calendars/missing/events").with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/events/missing").with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                Arguments.of("title", "   "), Arguments.of("title", "x".repeat(256)),
                Arguments.of("location", "x".repeat(256)), Arguments.of("calendarId", ""),
                Arguments.of("allDay", null), Arguments.of("sourceSystem", "HIJRI"),
                Arguments.of("sourceSystem", "MALAYALAM"), Arguments.of("sourceSystem", null),
                Arguments.of("timeZone", "Not/AZone"), Arguments.of("timeZone", null),
                Arguments.of("sourceStart", null),
                Arguments.of("sourceStart", Map.of("year", 2026, "month", 2, "day", 30, "time", "09:00")),
                Arguments.of("sourceStart", Map.of("year", 2026, "month", 11, "day", 30, "time", "25:00")),
                Arguments.of("sourceStart", Map.of("year", 2026, "month", 11, "day", 30)),
                Arguments.of("sourceStart", Map.of("year", 2026, "month", 3, "day", 8, "time", "02:30")),
                Arguments.of("sourceStart", Map.of("year", 2026, "month", 11, "day", 1, "time", "01:30")),
                Arguments.of("sourceEnd", Map.of("year", 2026, "month", 11, "day", 30, "time", "08:00")),
                Arguments.of("sourceEnd", Map.of("year", 2026, "month", 11, "day", 30, "time", "09:00")),
                Arguments.of("sourceEnd", Map.of("year", 2026, "month", 12, "day", 1)),
                Arguments.of("recurrence", Map.of("frequency", "DAILY", "interval", 1)));
    }

    @ParameterizedTest
    @MethodSource("invalidFields")
    void rejectsInvalidFieldsWithoutPersisting(String field, Object value) throws Exception {
        Map<String, Object> request = input();
        request.put(field, value);
        long before = events.count();
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT"))
                .andExpect(jsonPath("$.fieldErrors." + field).exists());
        assertEquals(before, events.count());
    }

    @Test
    void rejectsAllDayTimeAndNonExclusiveEnd() throws Exception {
        var request = input();
        request.put("allDay", true);
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sourceStart").exists());
        request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30));
        request.put("sourceEnd", Map.of("year", 2026, "month", 11, "day", 30));
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sourceEnd").exists());
    }

    @Test
    void malformedJsonHasStructuredError() throws Exception {
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT"));
    }
}
