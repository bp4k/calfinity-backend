package net.bp4k.locationlens.controller;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.repository.CalendarRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StoredOccurrenceControllerTest {
    @Autowired MockMvc mvc;
    @Autowired CalendarRepository calendars;
    @Autowired net.bp4k.locationlens.repository.EventRepository events;

    @Test void readsPersistedEventsThroughTheRangeEndpoint() throws Exception {
        String id = calendars.saveAndFlush(new CalendarEntity("owner", "Display", CalendarType.GROUP, "#225e50")).getId();
        events.saveAndFlush(new net.bp4k.locationlens.entity.EventEntity(
                calendars.findById(id).orElseThrow(), "owner", "Stored holiday", true, null,
                net.bp4k.locationlens.enums.CalendarSystem.GREGORIAN,
                new net.bp4k.locationlens.entity.SourceDate(2026, 11, 29, null), null));
        mvc.perform(get("/api/v1/calendars/" + id + "/occurrences")
                .with(jwt().jwt(token -> token.subject("owner")))
                .param("start", "2026-11-01T00:00:00Z").param("end", "2026-12-01T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Stored holiday"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2026-11-30T00:00:00Z"));
    }
}
