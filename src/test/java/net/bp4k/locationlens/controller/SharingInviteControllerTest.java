package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post;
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
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * HTTP contract of {@code POST /api/v1/calendars/{id}/members}, including
 * the end-to-end path where a user's own API request makes them invitable.
 * Test IDs H1 to H6 match the approved plan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SharingInviteControllerTest {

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

    private MockHttpServletRequestBuilder inviteRequest(String body) {
        return post("/api/v1/calendars/" + calendar.getId() + "/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String body(String email, String role) {
        return "{\"email\":\"" + email + "\",\"role\":\"" + role + "\"}";
    }

    private static MockHttpServletRequestBuilder asOwner(
            MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(OWNER)));
    }

    // H1
    @Test
    void missingOrInvalidTokenIsUnauthorized() throws Exception {
        mockMvc.perform(inviteRequest(body("bob@example.com", "VIEWER")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(inviteRequest(body("bob@example.com", "VIEWER"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    // H2
    @Test
    void ownerInviteReturnsCreatedPendingMembership() throws Exception {
        fixtures.registerUser(BOB, "bob@example.com");
        mockMvc.perform(asOwner(inviteRequest(body("bob@example.com", "EDITOR"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(BOB))
                .andExpect(jsonPath("$.role").value("EDITOR"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.joinedAt").exists());
    }

    // H3
    @Test
    void unknownRoleNameIsBadRequest() throws Exception {
        fixtures.registerUser(BOB, "bob@example.com");
        mockMvc.perform(asOwner(inviteRequest(body("bob@example.com", "ADMIN"))))
                .andExpect(status().isBadRequest());
    }

    // H4
    @Test
    void malformedOrEmptyBodyIsBadRequest() throws Exception {
        mockMvc.perform(asOwner(inviteRequest("{")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(asOwner(inviteRequest("")))
                .andExpect(status().isBadRequest());
    }

    // H5
    @Test
    void userBecomesInvitableAfterTheirFirstApiRequest() throws Exception {
        mockMvc.perform(get("/api/v1/calendars").with(jwt().jwt(token -> token
                        .subject(BOB).claim("email", "Bob@Example.com"))))
                .andExpect(status().isOk());

        mockMvc.perform(asOwner(inviteRequest(body("bob@example.com", "VIEWER"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(BOB));
    }

    // H6
    @Test
    void userWithoutEmailClaimIsNotInvitable() throws Exception {
        mockMvc.perform(get("/api/v1/calendars")
                        .with(jwt().jwt(token -> token.subject(BOB))))
                .andExpect(status().isOk());

        mockMvc.perform(asOwner(inviteRequest(body("bob@example.com", "VIEWER"))))
                .andExpect(status().isNotFound());
    }
}
