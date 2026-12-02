package net.bp4k.locationlens.controller;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.EventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CalendarSubscriptionControllerTest {
    @Autowired MockMvc mvc;
    @Autowired CalendarRepository calendars;
    @Autowired EventRepository events;
    @Autowired ObjectMapper json;

    @Test
    void ownerCreatesAndRevokesRefreshableFeed() throws Exception {
        CalendarEntity calendar = calendars.saveAndFlush(
                new CalendarEntity("subscription-owner", "Personal", CalendarType.GROUP, "#225e50"));
        String path = "/api/v1/calendars/" + calendar.getId() + "/subscriptions";
        var owner = jwt().jwt(token -> token.subject("subscription-owner"));
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(jwt().jwt(token -> token.subject("another-user"))))
                .andExpect(status().isForbidden());

        var response = mvc.perform(post(path).with(owner))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse();
        var subscription = json.readTree(response.getContentAsString());
        String feed = "/api/v1/" + subscription.get("feedPath").asText();
        String id = subscription.get("id").asText();
        mvc.perform(get(path).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].feedPath").doesNotExist());

        mvc.perform(get(feed)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/calendar"));
        events.saveAndFlush(new EventEntity(calendar, "subscription-owner", "New event", true, null,
                CalendarSystem.GREGORIAN, new SourceDate(2026, 12, 6, null), null));
        mvc.perform(get(feed)).andExpect(status().isOk())
                .andExpect(content().string(containsString("SUMMARY:New event")));
        mvc.perform(delete(path + "/" + id).with(owner)).andExpect(status().isNoContent());
        mvc.perform(get(feed)).andExpect(status().isNotFound());
    }
}
