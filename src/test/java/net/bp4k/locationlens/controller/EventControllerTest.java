package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.hasSize;

import java.time.Duration;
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
import org.junit.jupiter.params.provider.ValueSource;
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
    @Autowired jakarta.persistence.EntityManager entityManager;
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
    void loadsOneHundredStoredEventsWithinTwoSecondsOnEachRequest() throws Exception {
        for (int index = 1; index <= 100; index++) {
            Map<String, Object> request = input();
            request.put("title", "Meeting " + index);
            create("owner", request);
        }
        entityManager.flush();

        // BB-18 API portion: measure five reads after seeding the isolated database.
        for (int attempt = 1; attempt <= 5; attempt++) {
            entityManager.clear();
            int load = attempt;
            assertTimeout(Duration.ofSeconds(2), () -> mvc.perform(
                    get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                            .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-01T00:00:00Z")
                            .with(jwt().jwt(token -> token.subject("owner"))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(100))),
                    () -> "Calendar occurrence load " + load + " exceeded two seconds");
        }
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
                Arguments.of("allDay", null), Arguments.of("sourceSystem", null),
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

    @Test
    void updatesEventAndOccurrencesWithoutChangingCreatorOrIdentity() throws Exception {
        JsonNode saved = create("owner", input());
        String id = saved.get("id").asText();
        var createdAt = events.findById(id).orElseThrow().getCreatedAt();
        var request = input();
        request.put("version", saved.get("version").asLong());
        request.put("title", " Updated meeting ");
        request.put("createdByUserId", "spoofed");
        request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30, "time", "11:00:30.123456"));
        request.remove("sourceEnd");
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Updated meeting"))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.sourceEnd").isEmpty());
        var persisted = events.findById(id).orElseThrow();
        assertEquals("owner", persisted.getCreatedByUserId());
        assertEquals(createdAt, persisted.getCreatedAt());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Updated meeting"))
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-11-30T16:00:30.123456Z"));
        mvc.perform(get("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
    }

    @ParameterizedTest
    @CsvSource({"OWNER,200", "EDITOR,200", "VIEWER,403", "PENDING,403", "REMOVED,403", "STRANGER,403"})
    void updateChecksCurrentMembershipAndRejectedUpdatesLeaveStorageUnchanged(String role, int status) throws Exception {
        JsonNode saved = create("owner", input());
        if (!role.equals("OWNER") && !role.equals("STRANGER")) {
            var membership = new CalendarMembershipEntity(calendar, "member",
                    role.equals("EDITOR") ? CalendarRole.EDITOR : CalendarRole.VIEWER,
                    role.equals("PENDING") ? MembershipStatus.PENDING : MembershipStatus.ACTIVE);
            if (role.equals("REMOVED")) membership.setDeletedAt(Instant.now());
            memberships.saveAndFlush(membership);
        }
        var request = input();
        request.put("version", 0);
        request.put("title", "Edited");
        String id = saved.get("id").asText();
        mvc.perform(put("/api/v1/events/" + id)
                .with(jwt().jwt(token -> token.subject(role.equals("OWNER") ? "owner" : "member")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().is(status));
        var stored = events.findById(id).orElseThrow();
        assertEquals(status == 200 ? "Edited" : "Team meeting", stored.getTitle());
        assertEquals(status == 200 ? 1 : 0, stored.getVersion());
    }

    @ParameterizedTest
    @MethodSource("invalidFields")
    void updateReusesValidationWithoutPersistingInvalidChanges(String field, Object value) throws Exception {
        String id = create("owner", input()).get("id").asText();
        var request = input();
        request.put("version", 0);
        request.put(field, value);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors." + field).exists());
        assertEquals("Team meeting", events.findById(id).orElseThrow().getTitle());
        assertEquals(0, events.findById(id).orElseThrow().getVersion());
    }

    @Test
    void rejectsStaleVersionAndRequiresExplicitVersion() throws Exception {
        String id = create("owner", input()).get("id").asText();
        var request = input();
        for (Object version : new Object[] {null, -1}) {
            request.put("version", version);
            mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                    .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.version").exists());
        }
        request.put("version", 0);
        request.put("title", "First editor wins");
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        request.put("title", "Stale draft");
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVENT_CONFLICT"));
        assertEquals("First editor wins", events.findById(id).orElseThrow().getTitle());
        assertEquals(1, events.findById(id).orElseThrow().getVersion());
    }

    @Test
    void updatesToAllDayAndClearsOptionalFields() throws Exception {
        String id = create("owner", input()).get("id").asText();
        var request = input();
        request.put("version", 0);
        request.put("allDay", true);
        request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30));
        request.put("sourceEnd", Map.of("year", 2026, "month", 12, "day", 2));
        request.remove("description");
        request.remove("location");
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allDay").value(true))
                .andExpect(jsonPath("$.timeZone").isEmpty()).andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.location").isEmpty()).andExpect(jsonPath("$.sourceEnd.day").value(2));
    }

    @Test
    void updateRejectsMissingDeletedEventsDeletedCalendarsAndCalendarMoves() throws Exception {
        String id = create("owner", input()).get("id").asText();
        var request = input();
        request.put("version", 0);
        mvc.perform(put("/api/v1/events/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(request))).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/events/missing").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
        request.put("calendarId", "other-calendar");
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.calendarId").exists());
        request.put("calendarId", calendar.getId());
        var stored = events.findById(id).orElseThrow();
        stored.setStatus(EventStatus.DELETED);
        events.saveAndFlush(stored);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
        String activeId = create("owner", input()).get("id").asText();
        calendar.setDeletedAt(Instant.now());
        calendars.saveAndFlush(calendar);
        mvc.perform(put("/api/v1/events/" + activeId).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }

    // BB-06: deletion must remain effective after reloading persisted data.
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deletedEventRemainsAbsentFromReadsOccurrencesAndExportAfterReload(boolean allDay) throws Exception {
        var request = input();
        if (allDay) {
            request.put("allDay", true);
            request.put("sourceStart", Map.of("year", 2026, "month", 11, "day", 30));
            request.remove("sourceEnd");
        }
        String calendarId = calendar.getId();
        String id = create("owner", request).get("id").asText();
        mvc.perform(delete("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        entityManager.clear();
        var stored = events.findById(id).orElseThrow();
        assertEquals(EventStatus.DELETED, stored.getStatus());
        assertEquals("Team meeting", stored.getTitle());
        assertEquals("owner", stored.getCreatedByUserId());
        assertEquals(1, stored.getVersion());
        mvc.perform(get("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/events")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/occurrences")
                .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/calendar.ics")
                .param("start", "2026-11-30T00:00:00Z").param("end", "2026-12-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("BEGIN:VEVENT"))));
        mvc.perform(delete("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        request.put("version", 0);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
        assertEquals(EventStatus.DELETED, events.findById(id).orElseThrow().getStatus());
    }

    @ParameterizedTest
    @CsvSource({"OWNER,204", "EDITOR,204", "VIEWER,403", "PENDING,403", "REMOVED,403", "STRANGER,403"})
    void deletionChecksMembershipAndDeniedRequestsLeaveStorageUnchanged(String role, int status) throws Exception {
        String id = create("owner", input()).get("id").asText();
        if (!role.equals("OWNER") && !role.equals("STRANGER")) {
            var membership = new CalendarMembershipEntity(calendar, "member",
                    role.equals("EDITOR") ? CalendarRole.EDITOR : CalendarRole.VIEWER,
                    role.equals("PENDING") ? MembershipStatus.PENDING : MembershipStatus.ACTIVE);
            if (role.equals("REMOVED")) membership.setDeletedAt(Instant.now());
            memberships.saveAndFlush(membership);
        }
        mvc.perform(delete("/api/v1/events/" + id)
                .with(jwt().jwt(token -> token.subject(role.equals("OWNER") ? "owner" : "member"))))
                .andExpect(status().is(status));
        entityManager.clear();
        var stored = events.findById(id).orElseThrow();
        assertEquals(status == 204 ? EventStatus.DELETED : EventStatus.ACTIVE, stored.getStatus());
        assertEquals(status == 204 ? 1 : 0, stored.getVersion());
        assertEquals("Team meeting", stored.getTitle());
    }

    @Test
    void deleteRequiresAuthenticationAndRejectsMissingEventsAndDeletedCalendars() throws Exception {
        String id = create("owner", input()).get("id").asText();
        mvc.perform(delete("/api/v1/events/" + id)).andExpect(status().isUnauthorized());
        assertEquals(EventStatus.ACTIVE, events.findById(id).orElseThrow().getStatus());
        mvc.perform(delete("/api/v1/events/missing").with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
        calendar.setDeletedAt(Instant.now());
        calendars.saveAndFlush(calendar);
        mvc.perform(delete("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNotFound());
        assertEquals(EventStatus.ACTIVE, events.findById(id).orElseThrow().getStatus());
    }

    // BB-10 / WB-05: the recurrence end date is inclusive; count starts at the series origin.
    @Test
    void savesWeeklySeriesAndExpandsOnlyOccurrencesIntersectingTheRequestedRange() throws Exception {
        var request = recurringInput("WEEKLY", Map.of("endDate", Map.of("year", 2027, "month", 4, "day", 19)));
        String id = create("owner", request).get("id").asText();
        entityManager.clear();
        mvc.perform(get("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recurrence.frequency").value("WEEKLY"))
                .andExpect(jsonPath("$.recurrence.endDate.day").value(19));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/events")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].recurrence.interval").value(1));
        var response = mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-05T00:00:00Z").param("end", "2027-04-27T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].eventId").value(id)).andExpect(jsonPath("$[0].recurring").value(true))
                .andExpect(jsonPath("$[2].sourceDate.day").value(19)).andReturn();
        assertEquals("2027-04-12T09:00:00Z", mapper.readTree(response.getResponse().getContentAsString()).get(1).get("gregorianStart").asText());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-19T09:30:00Z").param("end", "2027-04-20T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].gregorianStart").value("2027-04-19T09:00:00Z"));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-20T00:00:00Z").param("end", "2027-04-27T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    private Map<String, Object> recurringInput(String frequency, Map<String, Object> termination) {
        var request = input();
        request.put("timeZone", "UTC");
        request.put("sourceStart", Map.of("year", 2027, "month", 4, "day", 5, "time", "09:00"));
        request.put("sourceEnd", Map.of("year", 2027, "month", 4, "day", 5, "time", "10:00"));
        var rule = new LinkedHashMap<String, Object>(termination);
        rule.put("frequency", frequency);
        rule.put("interval", 1);
        if (frequency.equals("SELECTED_DAYS")) rule.put("daysOfWeek", java.util.List.of("MONDAY", "WEDNESDAY"));
        request.put("recurrence", rule);
        return request;
    }

    @ParameterizedTest
    @CsvSource({"DAILY,2027-04-07T09:00:00Z", "WEEKLY,2027-04-19T09:00:00Z",
        "MONTHLY,2027-06-05T09:00:00Z", "SELECTED_DAYS,2027-04-12T09:00:00Z"})
    void persistsAllSupportedFrequenciesAndCount(String frequency, String lastStart) throws Exception {
        String id = create("owner", recurringInput(frequency, Map.of("occurrenceCount", 3))).get("id").asText();
        entityManager.clear();
        assertEquals(3, events.findById(id).orElseThrow().getRecurrence().occurrenceCount());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-07-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].gregorianStart").value(lastStart));
    }

    @Test
    void allDayPreviewMatchesSavedSeriesAndExportsHaveStableDistinctInstanceUids() throws Exception {
        var request = recurringInput("WEEKLY", Map.of("occurrenceCount", 3));
        request.put("allDay", true);
        request.put("timeZone", "Asia/Kolkata");
        request.put("sourceStart", Map.of("year", 2027, "month", 4, "day", 5));
        request.put("sourceEnd", Map.of("year", 2027, "month", 4, "day", 7));
        String id = create("owner", request).get("id").asText();
        entityManager.clear();
        var preview = mvc.perform(post("/api/v1/events/recurrence/preview")
                .with(jwt().jwt(token -> token.subject("owner"))).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(request))).andExpect(status().isOk()).andReturn();
        var stored = mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-05-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner")))).andExpect(status().isOk()).andReturn();
        var previewDates = mapper.readTree(preview.getResponse().getContentAsString());
        var savedDates = mapper.readTree(stored.getResponse().getContentAsString());
        assertEquals(3, savedDates.size());
        for (int index = 0; index < 3; index++) {
            assertEquals(previewDates.get(index).get("gregorianStart"), savedDates.get(index).get("gregorianStart"));
            assertEquals(previewDates.get(index).get("gregorianEnd"), savedDates.get(index).get("gregorianEnd"));
        }
        assertEquals("2027-04-07T00:00:00Z", savedDates.get(0).get("gregorianEnd").asText());
        var export = mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/calendar.ics")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-05-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner")))).andExpect(status().isOk()).andReturn();
        var uids = export.getResponse().getContentAsString().lines().filter(line -> line.startsWith("UID:")).toList();
        assertEquals(3, uids.stream().distinct().count());
        var narrow = mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/calendar.ics")
                .param("start", "2027-04-12T00:00:00Z").param("end", "2027-04-14T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner")))).andExpect(status().isOk()).andReturn();
        assertTrue(narrow.getResponse().getContentAsString().contains("UID:" + id + "-2027-4-12@calfinity"));
    }

    // BB-19: a daily series ending on its start date has exactly one occurrence.
    @Test
    void inclusiveTerminationSupportsSameDayAndEarlierOfCountOrEnd() throws Exception {
        var request = recurringInput("DAILY", Map.of("occurrenceCount", 10,
                "endDate", Map.of("year", 2027, "month", 4, "day", 5)));
        create("owner", request);
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-05-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void editsAndDeletesWholeSeriesAndCanRemoveItsRecurrence() throws Exception {
        var request = recurringInput("DAILY", Map.of("occurrenceCount", 3));
        String id = create("owner", request).get("id").asText();
        entityManager.clear();
        request.put("version", 0);
        request.put("recurrence", Map.of("frequency", "WEEKLY", "interval", 2, "occurrenceCount", 2));
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.recurrence.interval").value(2));
        entityManager.clear();
        assertEquals(2, events.findById(id).orElseThrow().getRecurrence().interval());
        request.put("version", 1);
        request.put("recurrence", null);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recurrence").isEmpty());
        entityManager.clear();
        assertNull(events.findById(id).orElseThrow().getRecurrence());
        request.put("version", 2);
        request.put("recurrence", Map.of("frequency", "DAILY", "interval", 1, "occurrenceCount", 3));
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-05-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"frequency\":\"DAILY\",\"interval\":0,\"occurrenceCount\":2}",
        "{\"frequency\":\"DAILY\",\"interval\":1,\"occurrenceCount\":0}",
        "{\"frequency\":\"DAILY\",\"interval\":1,\"occurrenceCount\":501}",
        "{\"frequency\":\"DAILY\",\"interval\":2147483647,\"occurrenceCount\":2}",
        "{\"frequency\":\"WEEKLY\",\"interval\":1,\"endDate\":{\"year\":2027,\"month\":4,\"day\":4}}",
        "{\"frequency\":\"SELECTED_DAYS\",\"interval\":1,\"occurrenceCount\":2}"})
    void rejectsInvalidRulesWithoutSavingOrChangingAnEvent(String rule) throws Exception {
        var request = recurringInput("DAILY", Map.of("occurrenceCount", 2));
        String id = create("owner", request).get("id").asText();
        request.put("recurrence", mapper.readTree(rule));
        long before = events.count();
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.recurrence").exists());
        request.put("version", 0);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.recurrence").exists());
        assertEquals(before, events.count());
        assertEquals(0, events.findById(id).orElseThrow().getVersion());
        assertEquals(2, events.findById(id).orElseThrow().getRecurrence().occurrenceCount());
    }

    @Test
    void timedSeriesPreservesLocalClockTimeAcrossDstAndSupportsMissingEnd() throws Exception {
        var request = recurringInput("DAILY", Map.of("occurrenceCount", 3));
        request.put("timeZone", "America/New_York");
        request.put("sourceStart", Map.of("year", 2026, "month", 3, "day", 7, "time", "09:00:30.123456"));
        request.remove("sourceEnd");
        create("owner", request);
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2026-03-07T00:00:00Z").param("end", "2026-03-10T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-03-07T14:00:30.123456Z"))
                .andExpect(jsonPath("$[1].gregorianStart").value("2026-03-08T13:00:30.123456Z"))
                .andExpect(jsonPath("$[1].gregorianEnd").value("2026-03-08T13:00:30.123456Z"));
    }

    @Test
    void laterDstGapMovesBothEndpointsForwardWithoutReversingDuration() throws Exception {
        var request = recurringInput("DAILY", Map.of("occurrenceCount", 2));
        request.put("timeZone", "America/New_York");
        request.put("sourceStart", Map.of("year", 2026, "month", 3, "day", 7, "time", "02:30"));
        request.put("sourceEnd", Map.of("year", 2026, "month", 3, "day", 7, "time", "03:00"));
        create("owner", request);
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2026-03-08T00:00:00Z").param("end", "2026-03-09T00:00:00Z")
                .with(jwt().jwt(token -> token.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-03-08T07:30:00Z"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2026-03-08T08:00:00Z"));
        mvc.perform(post("/api/v1/events/recurrence/preview")
                .with(jwt().jwt(token -> token.subject("owner"))).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[1].gregorianEnd").value("2026-03-08T08:00:00Z"));
    }

    @Test
    void nullWeekdayJsonIsRejectedWithoutPersisting() throws Exception {
        var request = recurringInput("SELECTED_DAYS", Map.of("occurrenceCount", 2));
        request.put("recurrence", mapper.readTree("""
                {"frequency":"SELECTED_DAYS","interval":1,"occurrenceCount":2,"daysOfWeek":["MONDAY",null]}
                """));
        long before = events.count();
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
        assertEquals(before, events.count());
    }
}
