package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .put;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * HTTP contract of {@code PUT /api/v1/calendars/{id}/members/{memberId}}.
 * Test IDs R1 to R6 match the approved plan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SharingChangeRoleControllerTest {

    private static final String OWNER = "owner";
    private static final String BOB = "bob";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
    }

    private MockHttpServletRequestBuilder changeRequest(
            String memberId, String body) {
        return put("/api/v1/calendars/" + calendar.getId()
                        + "/members/" + memberId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String roleBody(String role) {
        return "{\"role\":\"" + role + "\"}";
    }

    private static MockHttpServletRequestBuilder asOwner(
            MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(OWNER)));
    }

    // R1
    @Test
    void missingOrInvalidTokenIsUnauthorized() throws Exception {
        mockMvc.perform(changeRequest(BOB, roleBody("EDITOR")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(changeRequest(BOB, roleBody("EDITOR"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    // R2
    @Test
    void ownerChangesInviteeRole() throws Exception {
        fixtures.invite(calendar, BOB, CalendarRole.VIEWER);
        mockMvc.perform(asOwner(changeRequest(BOB, roleBody("EDITOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(BOB))
                .andExpect(jsonPath("$.role").value("EDITOR"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.joinedAt").exists());
    }

    // R3
    @Test
    void unknownRoleNameIsBadRequest() throws Exception {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        mockMvc.perform(asOwner(changeRequest(BOB, roleBody("ADMIN"))))
                .andExpect(status().isBadRequest());
    }

    // R4
    @Test
    void malformedOrEmptyBodyIsBadRequest() throws Exception {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        mockMvc.perform(asOwner(changeRequest(BOB, "{")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(asOwner(changeRequest(BOB, "")))
                .andExpect(status().isBadRequest());
    }

    // R5
    @Test
    void demotingTheFinalOwnerIsConflict() throws Exception {
        mockMvc.perform(asOwner(changeRequest(OWNER, roleBody("EDITOR"))))
                .andExpect(status().isConflict());
    }

    // R6
    @Test
    void removedMemberIsNotFound() throws Exception {
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        fixtures.removeMember(removed);
        mockMvc.perform(asOwner(changeRequest(BOB, roleBody("EDITOR"))))
                .andExpect(status().isNotFound());
    }
}
