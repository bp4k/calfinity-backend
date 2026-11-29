package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.support.SharingFixtures;

/** HTTP contract of {@code GET /api/v1/calendars/{id}/members}. */
@SpringBootTest
@AutoConfigureMockMvc
class SharingControllerTest {

    private static final String OWNER_ID = "owner-1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CalendarRepository calendarRepository;

    @Autowired
    private CalendarMembershipRepository membershipRepository;

    private SharingFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new SharingFixtures(calendarRepository, membershipRepository);
        fixtures.clear();
    }

    private static String membersPath(String calendarId) {
        return "/api/v1/calendars/" + calendarId + "/members";
    }

    // C1
    @Test
    void missingTokenIsUnauthorized() throws Exception {
        CalendarEntity calendar = fixtures.createCalendar(OWNER_ID);
        mockMvc.perform(get(membersPath(calendar.getId())))
                .andExpect(status().isUnauthorized());
    }

    // C2
    @Test
    void invalidTokenIsUnauthorized() throws Exception {
        CalendarEntity calendar = fixtures.createCalendar(OWNER_ID);
        mockMvc.perform(get(membersPath(calendar.getId()))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    // C3
    @Test
    void ownerReceivesMemberArray() throws Exception {
        CalendarEntity calendar = fixtures.createCalendar(OWNER_ID);
        mockMvc.perform(get(membersPath(calendar.getId()))
                        .with(jwt().jwt(token -> token.subject(OWNER_ID))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(OWNER_ID))
                .andExpect(jsonPath("$[0].role").value("OWNER"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].joinedAt").exists());
    }

    // C4
    @Test
    void unknownCalendarIsNotFound() throws Exception {
        mockMvc.perform(get(membersPath("does-not-exist"))
                        .with(jwt().jwt(token -> token.subject(OWNER_ID))))
                .andExpect(status().isNotFound());
    }
}
