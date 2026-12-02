package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.EventRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CalendarConversionEventBlackBoxTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired CalendarRepository calendars;
    @Autowired EventRepository events;
    @Autowired jakarta.persistence.EntityManager entityManager;
    String calendarId;

    @BeforeEach
    void setUp() {
        calendarId = calendars.saveAndFlush(
                new CalendarEntity("owner", "Conversion", CalendarType.GROUP, "#4285F4")).getId();
    }

    private Map<String, Object> input(String system, Map<String, Object> date) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("calendarId", calendarId);
        request.put("title", "Holiday");
        request.put("allDay", true);
        request.put("sourceSystem", system);
        request.put("sourceStart", date);
        return request;
    }

    private JsonNode create(Map<String, Object> request) throws Exception {
        var result = mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void savesHijriAndDisplaysConvertedAllDayDateWithoutChangingSource() throws Exception {
        var request = input("HIJRI", Map.of("year", 1445, "month", 9, "day", 1));
        String id = create(request).get("id").asText();
        entityManager.clear();
        var event = events.findById(id).orElseThrow();
        assertEquals(1445, event.getSourceStart().getYear());
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/occurrences")
                .with(jwt().jwt(token -> token.subject("owner")))
                .param("start", "2024-03-11T00:00:00Z").param("end", "2024-03-12T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceSystem").value("HIJRI"))
                .andExpect(jsonPath("$[0].sourceDate.year").value(1445))
                .andExpect(jsonPath("$[0].gregorianStart").value("2024-03-11T00:00:00Z"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2024-03-12T00:00:00Z"));
    }

    @Test
    void editsBetweenCalendarSystemsAndDisplaysMalayalamDate() throws Exception {
        var request = input("GREGORIAN", Map.of("year", 2024, "month", 3, "day", 11));
        String id = create(request).get("id").asText();
        request.put("sourceSystem", "MALAYALAM");
        request.put("sourceStart", Map.of("year", 1202, "month", 1, "day", 1));
        request.put("version", 0);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceSystem").value("MALAYALAM"))
                .andExpect(jsonPath("$.sourceStart.year").value(1202));
        entityManager.clear();
        assertEquals(1202, events.findById(id).orElseThrow().getSourceStart().getYear());
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/occurrences")
                .with(jwt().jwt(token -> token.subject("owner")))
                .param("start", "2026-08-18T00:00:00Z").param("end", "2026-08-19T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceSystem").value("MALAYALAM"))
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-08-18T00:00:00Z"));
    }

    @Test
    void rejectsNonGregorianRecurrenceAndLeavesStorageUnchanged() throws Exception {
        var request = input("HIJRI", Map.of("year", 1445, "month", 9, "day", 1));
        request.put("recurrence", Map.of("frequency", "MONTHLY", "interval", 1, "occurrenceCount", 3));
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.recurrence").exists());
        assertEquals(0, events.count());
    }

    @Test
    void rejectsHijriTimedEventAtConvertedDaylightSavingGap() throws Exception {
        var request = input("HIJRI", Map.of("year", 1445, "month", 8, "day", 29, "time", "02:30"));
        request.put("allDay", false);
        request.put("timeZone", "America/New_York");
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sourceStart").exists());
    }

    @Test
    void timedHijriEventUsesConvertedDateAndLocalTimeZone() throws Exception {
        var request = input("HIJRI", Map.of("year", 1445, "month", 9, "day", 1, "time", "00:30"));
        request.put("sourceEnd", Map.of("year", 1445, "month", 9, "day", 1, "time", "01:30"));
        request.put("allDay", false);
        request.put("timeZone", "Asia/Kolkata");
        String id = create(request).get("id").asText();
        entityManager.clear();
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/occurrences")
                .with(jwt().jwt(token -> token.subject("owner")))
                .param("start", "2024-03-10T00:00:00Z").param("end", "2024-03-11T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].eventId").value(id))
                .andExpect(jsonPath("$[0].sourceDate.time").value("00:30"))
                .andExpect(jsonPath("$[0].gregorianStart").value("2024-03-10T19:00:00Z"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2024-03-10T20:00:00Z"));
    }

    @Test
    void rejectsDay30InShortHijriMonthWithFieldError() throws Exception {
        var request = input("HIJRI", Map.of("year", 1445, "month", 1, "day", 30));
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sourceStart").exists());
        assertEquals(0, events.count());
    }

    @Test
    void storesMalayalamDay32AndUsesExclusiveEndAcrossYearBoundary() throws Exception {
        var request = input("MALAYALAM", Map.of("year", 1201, "month", 12, "day", 32));
        request.put("sourceEnd", Map.of("year", 1202, "month", 1, "day", 1));
        String id = create(request).get("id").asText();
        entityManager.clear();
        assertEquals(32, events.findById(id).orElseThrow().getSourceStart().getDay());
        mvc.perform(get("/api/v1/calendars/" + calendarId + "/occurrences")
                .with(jwt().jwt(token -> token.subject("owner")))
                .param("start", "2026-08-17T00:00:00Z").param("end", "2026-08-19T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].gregorianStart").value("2026-08-17T00:00:00Z"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2026-08-18T00:00:00Z"));
    }

    @Test
    void rejectingCalendarChangePreservesExistingGregorianRecurrence() throws Exception {
        var request = input("GREGORIAN", Map.of("year", 2026, "month", 8, "day", 18));
        request.put("recurrence", Map.of("frequency", "MONTHLY", "interval", 1, "occurrenceCount", 3));
        String id = create(request).get("id").asText();
        request.put("sourceSystem", "MALAYALAM");
        request.put("sourceStart", Map.of("year", 1202, "month", 1, "day", 1));
        request.put("version", 0);
        mvc.perform(put("/api/v1/events/" + id).with(jwt().jwt(token -> token.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.recurrence").exists());
        entityManager.clear();
        var event = events.findById(id).orElseThrow();
        assertEquals(net.bp4k.locationlens.enums.CalendarSystem.GREGORIAN, event.getSourceSystem());
        assertEquals(2026, event.getSourceStart().getYear());
        assertEquals(3, event.getRecurrence().occurrenceCount());
    }
}
