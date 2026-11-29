package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .content;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * HTTP contract of {@code DELETE /api/v1/calendars/{id}/members/{memberId}}.
 * Test IDs Y1 to Y6 match the approved plan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SharingRemoveControllerTest {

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

    private String membersPath() {
        return "/api/v1/calendars/" + calendar.getId() + "/members";
    }

    private MockHttpServletRequestBuilder removeRequest(String memberId) {
        return delete(membersPath() + "/" + memberId);
    }

    private static MockHttpServletRequestBuilder as(
            String userId, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(userId)));
    }

    // Y1
    @Test
    void missingOrInvalidTokenIsUnauthorized() throws Exception {
        mockMvc.perform(removeRequest(BOB))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(removeRequest(BOB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    // Y2
    @Test
    void ownerRemovesMember() throws Exception {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        mockMvc.perform(as(OWNER, removeRequest(BOB)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(as(OWNER, get(membersPath())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(OWNER));
    }

    // Y3
    @Test
    void memberRemovesThemselves() throws Exception {
        fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        mockMvc.perform(as(BOB, removeRequest(BOB)))
                .andExpect(status().isNoContent());
    }

    // Y4
    @Test
    void ownerRemovingThemselvesIsConflict() throws Exception {
        mockMvc.perform(as(OWNER, removeRequest(OWNER)))
                .andExpect(status().isConflict());
    }

    // Y5
    @Test
    void unknownMemberIsNotFound() throws Exception {
        mockMvc.perform(as(OWNER, removeRequest("nobody")))
                .andExpect(status().isNotFound());
    }

    // Y6
    @Test
    void viewerRemovingSomeoneElseIsForbidden() throws Exception {
        fixtures.addMember(calendar, "viewer", CalendarRole.VIEWER);
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        mockMvc.perform(as("viewer", removeRequest(BOB)))
                .andExpect(status().isForbidden());
    }
}
