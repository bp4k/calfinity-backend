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
import net.bp4k.locationlens.support.SharingFixtures;

/** HTTP contract of {@code GET /api/v1/calendars/{id}/members}. */
@SpringBootTest
@AutoConfigureMockMvc
class SharingControllerTest {

    private static final String OWNER_ID = "owner-1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SharingFixtures fixtures;

    @BeforeEach
    void setUp() {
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

    @Test
    void listsEmailsForOwnerActiveAndPendingMembers() throws Exception {
        var calendar = fixtures.createCalendar(OWNER_ID);
        fixtures.addMember(calendar, "editor", net.bp4k.locationlens.enums.CalendarRole.EDITOR);
        fixtures.registerUser("editor", "editor@example.com");
        fixtures.invite(calendar, "invitee", net.bp4k.locationlens.enums.CalendarRole.VIEWER);
        mockMvc.perform(get(membersPath(calendar.getId()))
                .with(jwt().jwt(token -> token.subject(OWNER_ID).claim("email", "owner@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == 'owner-1')].email").value("owner@example.com"))
                .andExpect(jsonPath("$[?(@.userId == 'editor')].email").value("editor@example.com"))
                .andExpect(jsonPath("$[?(@.userId == 'invitee')].email").value("invitee@example.com"));
    }

    @Test
    void authenticatedSelfRouteLeavesOrDeclinesAndCannotRemoveOwner() throws Exception {
        var calendar = fixtures.createCalendar(OWNER_ID);
        fixtures.addMember(calendar, "viewer", net.bp4k.locationlens.enums.CalendarRole.VIEWER);
        fixtures.invite(calendar, "invitee", net.bp4k.locationlens.enums.CalendarRole.EDITOR);
        String path = membersPath(calendar.getId()) + "/me";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path))
                .andExpect(status().isUnauthorized());
        for (String subject : java.util.List.of("viewer", "invitee")) {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path)
                    .with(jwt().jwt(token -> token.subject(subject))))
                    .andExpect(status().isNoContent());
            org.junit.jupiter.api.Assertions.assertNotNull(fixtures.findMembership(calendar, subject).orElseThrow().getDeletedAt());
            mockMvc.perform(get(membersPath(calendar.getId())).with(jwt().jwt(token -> token.subject(subject))))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path)
                .with(jwt().jwt(token -> token.subject(OWNER_ID))))
                .andExpect(status().isConflict());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path)
                .with(jwt().jwt(token -> token.subject("outsider"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void sessionPostEndpointsAcceptRefreshProofWithoutAnAccessToken() throws Exception {
        for (String path : java.util.List.of("/api/v1/session/refresh", "/api/v1/session/logout")) {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }
}
