package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.repository.*;
import tools.jackson.databind.*;

@SpringBootTest @AutoConfigureMockMvc @Transactional
class SourceCalendarSeriesControllerTest {
    @Autowired MockMvc mvc; @Autowired ObjectMapper mapper;
    @Autowired CalendarRepository calendars; @Autowired EventRepository events;
    @Autowired jakarta.persistence.EntityManager em;
    String calendar;
    @BeforeEach void setup() { calendar = calendars.saveAndFlush(new CalendarEntity("owner", "Source calendar", CalendarType.GROUP, "#4285F4")).getId(); }
    @ParameterizedTest @CsvSource({"HIJRI,MONTHLY", "MALAYALAM,MONTHLY", "GREGORIAN,YEARLY", "HIJRI,YEARLY", "MALAYALAM,YEARLY"})
    void previewSaveReadUpdateRangeExportAndDeleteKeepTheSourceSeries(String system, String frequency) throws Exception {
        var date = Map.of("year", system.equals("HIJRI") ? 1445 : system.equals("MALAYALAM") ? 1202 : 2024, "month", 1, "day", 1);
        var rule = Map.of("frequency", frequency, "interval", 1, "occurrenceCount", 3);
        var body = new LinkedHashMap<String,Object>();
        body.put("allDay", true); body.put("timeZone", "UTC"); body.put("sourceSystem", system);
        body.put("sourceStart", date); body.put("sourceEnd", date); body.put("recurrence", rule);
        String preview = mvc.perform(post("/api/v1/events/recurrence/preview").with(jwt().jwt(t->t.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andReturn().getResponse().getContentAsString();
        JsonNode expected = mapper.readTree(preview);
        assertEquals(0, events.count(), "Preview must never persist events");
        body.put("calendarId", calendar); body.put("title", "Cultural event"); body.remove("sourceEnd");
        var created = mvc.perform(post("/api/v1/events").with(jwt().jwt(t->t.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sourceSystem").value(system)).andReturn();
        String id = mapper.readTree(created.getResponse().getContentAsString()).get("id").asText();
        em.clear();
        var stored = events.findById(id).orElseThrow();
        assertEquals(date.get("year"), stored.getSourceStart().getYear());
        assertEquals(3, stored.getRecurrence().occurrenceCount());
        String from = expected.get(0).get("gregorianStart").asText();
        String to = expected.get(0).get("gregorianEnd").asText();
        JsonNode actual = readOccurrenceWindows(expected);
        for(int i=0; i<3; i++) {
            assertEquals(expected.get(i).get("gregorianStart"), actual.get(i).get("gregorianStart"));
            assertEquals(expected.get(i).get("gregorianEnd"), actual.get(i).get("gregorianEnd"));
            assertEquals(expected.get(i).get("sourceDate"), actual.get(i).get("sourceDate"));
            assertEquals(system, actual.get(i).get("sourceSystem").asText());
        }
        mvc.perform(get("/api/v1/events/"+id).with(jwt().jwt(t->t.subject("owner"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recurrence.frequency").value(frequency));
        mvc.perform(get("/api/v1/calendars/"+calendar+"/calendar.ics").with(jwt().jwt(t->t.subject("owner"))).param("start",from).param("end",to))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("BEGIN:VEVENT")));
        body.put("version",0); body.put("title","Edited series");
        mvc.perform(put("/api/v1/events/"+id).with(jwt().jwt(t->t.subject("owner"))).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sourceStart.year").value(date.get("year")));
        mvc.perform(put("/api/v1/events/"+id).with(jwt().jwt(t->t.subject("owner"))).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/events/"+id).with(jwt().jwt(t->t.subject("stranger")))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/events/"+id).with(jwt().jwt(t->t.subject("owner")))).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/calendars/"+calendar+"/occurrences").with(jwt().jwt(t->t.subject("owner"))).param("start",from).param("end",to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest @CsvSource({"HIJRI,MONTHLY", "MALAYALAM,MONTHLY", "GREGORIAN,YEARLY", "HIJRI,YEARLY", "MALAYALAM,YEARLY"})
    void timedMultiDaySavedSeriesMatchesPreview(String system, String frequency) throws Exception {
        int year = system.equals("HIJRI") ? 1445 : system.equals("MALAYALAM") ? 1202 : 2024;
        var body = new LinkedHashMap<String,Object>();
        body.put("allDay",false); body.put("timeZone","Asia/Kolkata"); body.put("sourceSystem",system);
        body.put("sourceStart",Map.of("year",year,"month",1,"day",1,"time","09:00:00"));
        body.put("sourceEnd",Map.of("year",year,"month",1,"day",2,"time","10:30:00"));
        body.put("recurrence",Map.of("frequency",frequency,"interval",1,"occurrenceCount",2));
        var preview = mvc.perform(post("/api/v1/events/recurrence/preview").with(jwt().jwt(t->t.subject("owner")))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))).andExpect(status().isOk()).andReturn();
        JsonNode expected = mapper.readTree(preview.getResponse().getContentAsString());
        body.put("calendarId",calendar); body.put("title","Timed source series");
        mvc.perform(post("/api/v1/events").with(jwt().jwt(t->t.subject("owner"))).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body))).andExpect(status().isCreated());
        em.clear();
        JsonNode actual = readOccurrenceWindows(expected);
        for(int i=0;i<2;i++) {
            assertEquals(expected.get(i).get("gregorianStart"),actual.get(i).get("gregorianStart"));
            assertEquals(expected.get(i).get("gregorianEnd"),actual.get(i).get("gregorianEnd"));
            assertEquals(expected.get(i).get("sourceDate").get("year"),actual.get(i).get("sourceDate").get("year"));
        }
    }
    /** The range endpoint permits at most 12 months, so read each occurrence separately. */
    private JsonNode readOccurrenceWindows(JsonNode expected) throws Exception {
        var combined = mapper.createArrayNode();
        for (JsonNode occurrence : expected) {
            var response = mvc.perform(get("/api/v1/calendars/"+calendar+"/occurrences")
                    .with(jwt().jwt(t->t.subject("owner")))
                    .param("start",occurrence.get("gregorianStart").asText())
                    .param("end",occurrence.get("gregorianEnd").asText()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andReturn();
            combined.add(mapper.readTree(response.getResponse().getContentAsString()).get(0));
        }
        return combined;
    }

}
