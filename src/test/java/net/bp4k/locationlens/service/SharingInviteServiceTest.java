package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.bp4k.locationlens.support.SharingFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.InviteMemberRequest;
import net.bp4k.locationlens.dto.MembershipResponse;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;

/**
 * Black-box tests of {@link SharingService#inviteMember}. Test IDs (V1 to
 * V26) match the approved test plan.
 */
@SpringBootTest
class SharingInviteServiceTest {

    private static final String OWNER = "owner";
    private static final String OWNER_EMAIL = "owner@example.com";
    private static final String BOB = "bob";
    private static final String BOB_EMAIL = "bob@example.com";
    private static final String STRANGER = "stranger";

    @Autowired
    private SharingService sharingService;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
        fixtures.registerUser(OWNER, OWNER_EMAIL);
        fixtures.registerUser(BOB, BOB_EMAIL);
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    private MembershipResponse invite(
            String caller, String email, CalendarRole role) {
        return sharingService.inviteMember(caller, calendar.getId(),
                new InviteMemberRequest(email, role));
    }

    private void assertInviteStatus(
            int expected, String caller, String email, CalendarRole role) {
        assertStatus(expected, () -> invite(caller, email, role));
    }

    private MembershipResponse memberSeenByOwner(String userId) {
        return sharingService.getMembers(OWNER, calendar.getId()).stream()
                .filter(member -> member.userId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new AssertionError(userId + " not listed"));
    }

    // V1
    @Test
    void nullOwnerIsUnauthorized() {
        assertInviteStatus(401, null, BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V2
    @Test
    void blankOwnerIsUnauthorized() {
        assertInviteStatus(401, "  ", BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V3
    @Test
    void nullRequestIsBadRequest() {
        assertStatus(400,
                () -> sharingService.inviteMember(OWNER, calendar.getId(), null));
    }

    // V4
    @Test
    void nullEmailIsBadRequest() {
        assertInviteStatus(400, OWNER, null, CalendarRole.VIEWER);
    }

    // V5
    @Test
    void blankEmailIsBadRequest() {
        assertInviteStatus(400, OWNER, "   ", CalendarRole.VIEWER);
    }

    // V6
    @Test
    void malformedEmailIsBadRequest() {
        assertInviteStatus(400, OWNER, "no-at-sign", CalendarRole.VIEWER);
    }

    // V7
    @Test
    void overlongEmailIsBadRequest() {
        String email = "a".repeat(243) + "@example.com"; // 255 characters
        assertInviteStatus(400, OWNER, email, CalendarRole.VIEWER);
    }

    // V8
    @Test
    void nullRoleIsBadRequest() {
        assertInviteStatus(400, OWNER, BOB_EMAIL, null);
    }

    // V9
    @Test
    void ownerRoleIsBadRequest() {
        assertInviteStatus(400, OWNER, BOB_EMAIL, CalendarRole.OWNER);
    }

    // V10
    @Test
    void missingCalendarIsNotFound() {
        assertStatus(404, () -> sharingService.inviteMember(OWNER, "missing",
                new InviteMemberRequest(BOB_EMAIL, CalendarRole.VIEWER)));
    }

    // V11
    @Test
    void deletedCalendarIsNotFound() {
        fixtures.deleteCalendar(calendar);
        assertInviteStatus(404, OWNER, BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V12
    @Test
    void editorCannotInvite() {
        fixtures.addMember(calendar, "editor", CalendarRole.EDITOR);
        assertInviteStatus(403, "editor", BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V13
    @Test
    void viewerCannotInvite() {
        fixtures.addMember(calendar, "viewer", CalendarRole.VIEWER);
        assertInviteStatus(403, "viewer", BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V14
    @Test
    void strangerCannotInvite() {
        assertInviteStatus(403, STRANGER, BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V15
    @Test
    void unknownEmailIsNotFound() {
        assertInviteStatus(404, OWNER, "nobody@example.com", CalendarRole.VIEWER);
    }

    // V16
    @Test
    void selfInviteIsBadRequest() {
        assertInviteStatus(400, OWNER, OWNER_EMAIL, CalendarRole.EDITOR);
    }

    // V17
    @Test
    void selfInviteIgnoresCaseAndSpaces() {
        assertInviteStatus(400, OWNER, "  Owner@Example.COM ", CalendarRole.EDITOR);
    }

    // V18
    @Test
    void activeMemberIsConflict() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertInviteStatus(409, OWNER, BOB_EMAIL, CalendarRole.EDITOR);
    }

    // V19
    @Test
    void pendingInviteeIsConflict() {
        invite(OWNER, BOB_EMAIL, CalendarRole.VIEWER);
        assertInviteStatus(409, OWNER, BOB_EMAIL, CalendarRole.VIEWER);
    }

    // V20
    @Test
    void ownerInvitesEditor() {
        MembershipResponse invited = invite(OWNER, BOB_EMAIL, CalendarRole.EDITOR);
        assertEquals(BOB, invited.userId());
        assertEquals(CalendarRole.EDITOR, invited.role());
        assertEquals(MembershipStatus.PENDING, invited.status());

        MembershipResponse listed = memberSeenByOwner(BOB);
        assertEquals(CalendarRole.EDITOR, listed.role());
        assertEquals(MembershipStatus.PENDING, listed.status());
    }

    // V21
    @Test
    void ownerInvitesViewer() {
        MembershipResponse invited = invite(OWNER, BOB_EMAIL, CalendarRole.VIEWER);
        assertEquals(CalendarRole.VIEWER, invited.role());
        assertEquals(MembershipStatus.PENDING, invited.status());
    }

    // V22
    @Test
    void emailIsMatchedIgnoringCaseAndSpaces() {
        MembershipResponse invited =
                invite(OWNER, " Bob@Example.COM ", CalendarRole.VIEWER);
        assertEquals(BOB, invited.userId());
    }

    // V23
    @Test
    void removedMemberCanBeReinvited() {
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        fixtures.removeMember(removed);

        MembershipResponse invited = invite(OWNER, BOB_EMAIL, CalendarRole.VIEWER);
        assertEquals(MembershipStatus.PENDING, invited.status());
        assertEquals(CalendarRole.VIEWER, invited.role());
        assertEquals(1, fixtures.membershipRowCount(calendar));
        assertEquals(MembershipStatus.PENDING, memberSeenByOwner(BOB).status());
    }

    // V24
    @Test
    void badRequestTakesPrecedenceOverMissingCalendar() {
        assertStatus(400, () -> sharingService.inviteMember(OWNER, "missing",
                new InviteMemberRequest("no-at-sign", CalendarRole.VIEWER)));
    }

    // V25
    @Test
    void missingCalendarTakesPrecedenceOverForbidden() {
        assertStatus(404, () -> sharingService.inviteMember(STRANGER, "missing",
                new InviteMemberRequest(BOB_EMAIL, CalendarRole.VIEWER)));
    }

    // V26: a non-owner must not be able to probe which emails exist.
    @Test
    void forbiddenTakesPrecedenceOverUnknownEmail() {
        assertInviteStatus(403, STRANGER, "nobody@example.com", CalendarRole.VIEWER);
    }
}
