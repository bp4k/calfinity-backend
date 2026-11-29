package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.MembershipResponse;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * Black-box tests of {@link SharingService#changeMemberRole}. Test IDs (C1
 * to C22) match the approved test plan.
 */
@SpringBootTest
class SharingChangeRoleServiceTest {

    private static final String OWNER = "owner";
    private static final String BOB = "bob";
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
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    private MembershipResponse change(
            String caller, String memberId, CalendarRole role) {
        return sharingService.changeMemberRole(
                caller, calendar.getId(), memberId, role);
    }

    private void assertChangeStatus(
            int expected, String caller, String memberId, CalendarRole role) {
        assertStatus(expected, () -> change(caller, memberId, role));
    }

    private MembershipResponse memberSeenByOwner(String userId) {
        return sharingService.getMembers(OWNER, calendar.getId()).stream()
                .filter(member -> member.userId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new AssertionError(userId + " not listed"));
    }

    // C1
    @Test
    void nullOwnerIsUnauthorized() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(401, null, BOB, CalendarRole.EDITOR);
    }

    // C2
    @Test
    void blankOwnerIsUnauthorized() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(401, "  ", BOB, CalendarRole.EDITOR);
    }

    // C3
    @Test
    void nullRoleIsBadRequest() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(400, OWNER, BOB, null);
    }

    // C4: ownership transfer is not supported.
    @Test
    void ownerRoleIsBadRequest() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(400, OWNER, BOB, CalendarRole.OWNER);
    }

    // C5
    @Test
    void missingCalendarIsNotFound() {
        assertStatus(404, () -> sharingService.changeMemberRole(
                OWNER, "missing", BOB, CalendarRole.EDITOR));
    }

    // C6
    @Test
    void deletedCalendarIsNotFound() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        fixtures.deleteCalendar(calendar);
        assertChangeStatus(404, OWNER, BOB, CalendarRole.EDITOR);
    }

    // C7
    @Test
    void editorCannotChangeRoles() {
        fixtures.addMember(calendar, "editor", CalendarRole.EDITOR);
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(403, "editor", BOB, CalendarRole.EDITOR);
    }

    // C8
    @Test
    void viewerCannotChangeRoles() {
        fixtures.addMember(calendar, "viewer", CalendarRole.VIEWER);
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(403, "viewer", BOB, CalendarRole.EDITOR);
    }

    // C9
    @Test
    void strangerCannotChangeRoles() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertChangeStatus(403, STRANGER, BOB, CalendarRole.EDITOR);
    }

    // C10
    @Test
    void demotingTheFinalOwnerIsConflict() {
        assertChangeStatus(409, OWNER, OWNER, CalendarRole.EDITOR);
    }

    // C11
    @Test
    void demotingTheOwnerIsConflictEvenWithStrayMembershipRow() {
        CalendarMembershipEntity stray =
                fixtures.addMember(calendar, OWNER, CalendarRole.VIEWER);
        assertChangeStatus(409, OWNER, OWNER, CalendarRole.EDITOR);
        assertEquals(CalendarRole.OWNER,
                sharingService.getMembers(OWNER, calendar.getId()).get(0).role());
        assertEquals(CalendarRole.VIEWER, stray.getRole());
    }

    // C12
    @Test
    void unknownMemberIsNotFound() {
        assertChangeStatus(404, OWNER, "nobody", CalendarRole.EDITOR);
    }

    // C13
    @Test
    void removedMemberIsNotFound() {
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        fixtures.removeMember(removed);
        assertChangeStatus(404, OWNER, BOB, CalendarRole.EDITOR);
    }

    // C14
    @Test
    void promotingViewerToEditorGrantsEditorAccess() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertStatus(403, () -> sharingService.getMembers(BOB, calendar.getId()));

        MembershipResponse changed = change(OWNER, BOB, CalendarRole.EDITOR);
        assertEquals(BOB, changed.userId());
        assertEquals(CalendarRole.EDITOR, changed.role());
        assertEquals(MembershipStatus.ACTIVE, changed.status());
        assertEquals(CalendarRole.EDITOR, memberSeenByOwner(BOB).role());
        assertDoesNotThrow(() -> sharingService.getMembers(BOB, calendar.getId()));
    }

    // C15
    @Test
    void demotingEditorToViewerRemovesEditorAccess() {
        fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        assertDoesNotThrow(() -> sharingService.getMembers(BOB, calendar.getId()));

        MembershipResponse changed = change(OWNER, BOB, CalendarRole.VIEWER);
        assertEquals(CalendarRole.VIEWER, changed.role());
        assertStatus(403, () -> sharingService.getMembers(BOB, calendar.getId()));
    }

    // C16
    @Test
    void pendingInvitationKeepsPendingStatus() {
        fixtures.invite(calendar, BOB, CalendarRole.VIEWER);
        MembershipResponse changed = change(OWNER, BOB, CalendarRole.EDITOR);
        assertEquals(CalendarRole.EDITOR, changed.role());
        assertEquals(MembershipStatus.PENDING, changed.status());
        assertEquals(MembershipStatus.PENDING, memberSeenByOwner(BOB).status());
    }

    // C17
    @Test
    void sameRoleIsUnchangedSuccess() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        MembershipResponse before = memberSeenByOwner(BOB);
        MembershipResponse changed = change(OWNER, BOB, CalendarRole.VIEWER);
        assertEquals(before, changed);
    }

    // C18
    @Test
    void memberOfAnotherCalendarIsNotFound() {
        CalendarEntity other = fixtures.createCalendar("other-owner");
        fixtures.addMember(other, BOB, CalendarRole.VIEWER);
        assertChangeStatus(404, OWNER, BOB, CalendarRole.EDITOR);
    }

    // C19
    @Test
    void invalidRoleTakesPrecedenceOverMissingCalendar() {
        assertStatus(400, () -> sharingService.changeMemberRole(
                OWNER, "missing", BOB, null));
    }

    // C20
    @Test
    void missingCalendarTakesPrecedenceOverForbidden() {
        assertStatus(404, () -> sharingService.changeMemberRole(
                STRANGER, "missing", BOB, CalendarRole.EDITOR));
    }

    // C21: a non-owner learns nothing about the target.
    @Test
    void forbiddenTakesPrecedenceOverFinalOwnerConflict() {
        assertChangeStatus(403, STRANGER, OWNER, CalendarRole.EDITOR);
    }

    // C22: a non-owner cannot probe which users are members.
    @Test
    void forbiddenTakesPrecedenceOverUnknownMember() {
        assertChangeStatus(403, STRANGER, "nobody", CalendarRole.EDITOR);
    }
}
