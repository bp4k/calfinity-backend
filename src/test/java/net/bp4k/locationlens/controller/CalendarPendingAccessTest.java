package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .get;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * A {@code PENDING} invitation must not grant any calendar access until it
 * is accepted. Test IDs P1 to P5 match the approved plan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CalendarPendingAccessTest {

    private static final String CALENDARS = "/api/v1/calendars";
    private static final String OWNER = "owner";
    private static final String INVITEE = "invitee";
    private static final String UPDATE_BODY =
            "{\"name\":\"Renamed\",\"color\":\"#112233\"}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CalendarRepository calendarRepository;

    @Autowired
    private CalendarMembershipRepository membershipRepository;

    private SharingFixtures fixtures;
    private CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        fixtures = new SharingFixtures(calendarRepository, membershipRepository);
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
    }

    private static MockHttpServletRequestBuilder as(
            MockHttpServletRequestBuilder request, String userId) {
        return request.with(jwt().jwt(token -> token.subject(userId)));
    }

    private MockHttpServletRequestBuilder updateRequest() {
        return put(CALENDARS + "/" + calendar.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE_BODY);
    }

    // P1
    @Test
    void pendingInvitationIsNotListed() throws Exception {
        fixtures.invite(calendar, INVITEE, CalendarRole.VIEWER);
        mockMvc.perform(as(get(CALENDARS), INVITEE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // P2
    @Test
    void pendingInviteeCannotRead() throws Exception {
        fixtures.invite(calendar, INVITEE, CalendarRole.VIEWER);
        mockMvc.perform(as(get(CALENDARS + "/" + calendar.getId()), INVITEE))
                .andExpect(status().isForbidden());
    }

    // P3
    @Test
    void pendingEditorCannotUpdate() throws Exception {
        fixtures.invite(calendar, INVITEE, CalendarRole.EDITOR);
        mockMvc.perform(as(updateRequest(), INVITEE))
                .andExpect(status().isForbidden());
        assertEquals("Shared calendar", fixtures.reload(calendar).getName());
    }

    // P4: addMember stands in for invite then accept (see SharingFixtures).
    @Test
    void activeEditorCanListReadAndUpdate() throws Exception {
        fixtures.addMember(calendar, INVITEE, CalendarRole.EDITOR);
        mockMvc.perform(as(get(CALENDARS), INVITEE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(calendar.getId()))
                .andExpect(jsonPath("$[0].currentUserRole").value("EDITOR"));
        mockMvc.perform(as(get(CALENDARS + "/" + calendar.getId()), INVITEE))
                .andExpect(status().isOk());
        mockMvc.perform(as(updateRequest(), INVITEE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"));
    }

    // P5
    @Test
    void removedPendingInvitationGrantsNothing() throws Exception {
        CalendarMembershipEntity invitation =
                fixtures.invite(calendar, INVITEE, CalendarRole.EDITOR);
        fixtures.removeMember(invitation);
        mockMvc.perform(as(get(CALENDARS), INVITEE))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(as(get(CALENDARS + "/" + calendar.getId()), INVITEE))
                .andExpect(status().isForbidden());
    }
}
