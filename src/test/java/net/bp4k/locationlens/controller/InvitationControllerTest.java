package net.bp4k.locationlens.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.service.CalendarPermissionService;
import net.bp4k.locationlens.service.SharingService;
import net.bp4k.locationlens.service.UserDirectory;
import net.bp4k.locationlens.support.SharingFixtures;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InvitationControllerTest {
    private static final String OWNER = "accept-owner", GUEST = "accept-guest", OTHER = "accept-other";
    @Autowired MockMvc mvc;
    @Autowired CalendarRepository calendars;
    @Autowired CalendarMembershipRepository memberships;
    @Autowired SharingFixtures fixtures;
    @Autowired SharingService sharing;
    @Autowired jakarta.persistence.EntityManager entityManager;
    CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        calendar = calendars.saveAndFlush(new CalendarEntity(OWNER, "Invited calendar", CalendarType.GROUP, "#4285F4"));
    }

    private String acceptPath() { return "/api/v1/invitations/" + calendar.getId() + "/accept"; }

    private void invite(String role) throws Exception {
        fixtures.registerUser(GUEST, "accept-guest@example.test");
        mvc.perform(post("/api/v1/calendars/" + calendar.getId() + "/members")
                .with(jwt().jwt(token -> token.subject(OWNER))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"accept-guest@example.test\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void endpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/v1/invitations")).andExpect(status().isUnauthorized());
        mvc.perform(post(acceptPath())).andExpect(status().isUnauthorized());
    }

    // BB-12: sharing becomes usable only after the recipient accepts.
    @ParameterizedTest
    @ValueSource(strings = {"VIEWER", "EDITOR"})
    void inviteListAcceptAndAccessUseTheAssignedRole(String role) throws Exception {
        invite(role);
        mvc.perform(get("/api/v1/calendars/" + calendar.getId())
                .with(jwt().jwt(token -> token.subject(GUEST)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/calendars").with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/invitations").param("userId", OTHER)
                .with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].calendarId").value(calendar.getId()))
                .andExpect(jsonPath("$[0].calendarName").value("Invited calendar"))
                .andExpect(jsonPath("$[0].role").value(role)).andExpect(jsonPath("$[0].createdAt").exists());
        var before = memberships.findByCalendar_IdAndUserId(calendar.getId(), GUEST).orElseThrow();
        entityManager.refresh(before); // Compare database precision, not the pre-flush nanoseconds.
        Instant originalTime = before.getCreatedAt();
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"accept-other\",\"role\":\"OWNER\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(GUEST))
                .andExpect(jsonPath("$.role").value(role)).andExpect(jsonPath("$.status").value("ACTIVE"));
        entityManager.clear();
        var accepted = memberships.findByCalendar_IdAndUserId(calendar.getId(), GUEST).orElseThrow();
        assertEquals(originalTime, accepted.getCreatedAt());
        assertEquals(CalendarRole.valueOf(role), accepted.getRole());
        mvc.perform(get("/api/v1/calendars").with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].currentUserRole").value(role));
        mvc.perform(get("/api/v1/calendars/" + calendar.getId() + "/occurrences")
                .param("start", "2027-04-01T00:00:00Z").param("end", "2027-05-01T00:00:00Z")
                .with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/events").with(jwt().jwt(token -> token.subject(GUEST)))
                .contentType(MediaType.APPLICATION_JSON).content("""
                {"calendarId":"%s","title":"Accepted member event","allDay":true,
                 "sourceSystem":"GREGORIAN","sourceStart":{"year":2027,"month":4,"day":5}}
                """.formatted(calendar.getId())))
                .andExpect(status().is(role.equals("EDITOR") ? 201 : 403));
        mvc.perform(get("/api/v1/invitations").with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void inboxExcludesOtherUsersRemovedActiveAndDeletedCalendarInvitations() throws Exception {
        invite("VIEWER");
        memberships.saveAndFlush(new CalendarMembershipEntity(calendar, OTHER, CalendarRole.EDITOR, MembershipStatus.PENDING));
        for (int index = 0; index < 3; index++) {
            var otherCalendar = calendars.saveAndFlush(new CalendarEntity(OWNER, "Other", CalendarType.GROUP, "#4285F4"));
            var member = new CalendarMembershipEntity(otherCalendar, GUEST, CalendarRole.VIEWER,
                    index == 0 ? MembershipStatus.ACTIVE : MembershipStatus.PENDING);
            if (index == 1) member.setDeletedAt(Instant.now());
            if (index == 2) {
                otherCalendar.setDeletedAt(Instant.now());
                calendars.saveAndFlush(otherCalendar);
            }
            memberships.saveAndFlush(member);
        }
        mvc.perform(get("/api/v1/invitations").with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].calendarId").value(calendar.getId()));
        mvc.perform(get("/api/v1/invitations").with(jwt().jwt(token -> token.subject(OWNER))))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void strangersCannotAcceptForSomeoneElseAndOwnerRoleChangesArePreserved() throws Exception {
        invite("VIEWER");
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(OTHER)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"accept-guest\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INVITATION_NOT_AVAILABLE"));
        assertEquals(MembershipStatus.PENDING, memberships.findByCalendar_IdAndUserId(calendar.getId(), GUEST).orElseThrow().getStatus());
        sharing.changeMemberRole(OWNER, calendar.getId(), GUEST, CalendarRole.EDITOR);
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EDITOR"));
    }

    @Test
    void revokedAndDeclinedInvitationsCannotBeAcceptedButReinvitingWorks() throws Exception {
        invite("VIEWER");
        sharing.removeMember(OWNER, calendar.getId(), GUEST);
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isNotFound());
        var revoked = memberships.findByCalendar_IdAndUserId(calendar.getId(), GUEST).orElseThrow();
        assertNotNull(revoked.getDeletedAt());
        assertEquals(MembershipStatus.PENDING, revoked.getStatus());
        invite("EDITOR");
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EDITOR"));
        sharing.removeMember(GUEST, calendar.getId(), GUEST);
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingAndDeletedCalendarsNeverGrantMembership() throws Exception {
        mvc.perform(post("/api/v1/invitations/missing/accept").with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isNotFound());
        invite("VIEWER");
        calendar.setDeletedAt(Instant.now());
        calendars.saveAndFlush(calendar);
        assertEquals(0, memberships.acceptPendingInvitation(calendar.getId(), GUEST));
        mvc.perform(post(acceptPath()).with(jwt().jwt(token -> token.subject(GUEST))))
                .andExpect(status().isNotFound());
        assertEquals(MembershipStatus.PENDING, memberships.findByCalendar_IdAndUserId(calendar.getId(), GUEST).orElseThrow().getStatus());
    }

    @Test
    void concurrentRevocationCannotReturnAStalePendingOrDeletedMembershipAsAccepted() {
        var calendarRepo = mock(CalendarRepository.class);
        var memberRepo = mock(CalendarMembershipRepository.class);
        var service = new SharingService(calendarRepo, memberRepo, mock(UserDirectory.class),
                mock(CalendarPermissionService.class));
        when(calendarRepo.findByIdAndDeletedAtIsNull(calendar.getId())).thenReturn(Optional.of(calendar));
        var pending = new CalendarMembershipEntity(calendar, GUEST, CalendarRole.VIEWER, MembershipStatus.PENDING);
        when(memberRepo.findByCalendar_IdAndUserIdAndDeletedAtIsNull(calendar.getId(), GUEST))
                .thenReturn(Optional.of(pending));
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.acceptInvitation(GUEST, calendar.getId())).getStatusCode().value());
        pending.setStatus(MembershipStatus.ACTIVE);
        calendar.setDeletedAt(Instant.now()); // Calendar removed after the initial lookup.
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.acceptInvitation(GUEST, calendar.getId())).getStatusCode().value());
    }
}
