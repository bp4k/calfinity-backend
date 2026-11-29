package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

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
 * Black-box tests of {@link SharingService#removeMember}. Test IDs (X1 to
 * X23) match the approved test plan.
 */
@SpringBootTest
class SharingRemoveServiceTest {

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

    private void remove(String caller, String memberId) {
        sharingService.removeMember(caller, calendar.getId(), memberId);
    }

    private void assertRemoveStatus(int expected, String caller, String memberId) {
        assertStatus(expected, () -> remove(caller, memberId));
    }

    private List<String> listedUserIds() {
        return sharingService.getMembers(OWNER, calendar.getId()).stream()
                .map(MembershipResponse::userId)
                .toList();
    }

    // X1
    @Test
    void nullCallerIsUnauthorized() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(401, null, BOB);
    }

    // X2
    @Test
    void blankCallerIsUnauthorized() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(401, "  ", BOB);
    }

    // X3
    @Test
    void missingCalendarIsNotFound() {
        assertStatus(404,
                () -> sharingService.removeMember(OWNER, "missing", BOB));
    }

    // X4
    @Test
    void deletedCalendarIsNotFound() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        fixtures.deleteCalendar(calendar);
        assertRemoveStatus(404, OWNER, BOB);
    }

    // X5
    @Test
    void editorCannotRemoveOthers() {
        fixtures.addMember(calendar, "editor", CalendarRole.EDITOR);
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(403, "editor", BOB);
    }

    // X6
    @Test
    void viewerCannotRemoveOthers() {
        fixtures.addMember(calendar, "viewer", CalendarRole.VIEWER);
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(403, "viewer", BOB);
    }

    // X7
    @Test
    void strangerCannotRemoveMembers() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(403, STRANGER, BOB);
    }

    // X8
    @Test
    void ownerRemovingThemselvesIsConflict() {
        assertRemoveStatus(409, OWNER, OWNER);
    }

    // X9
    @Test
    void ownerRemovingThemselvesIsConflictEvenWithStrayRow() {
        fixtures.addMember(calendar, OWNER, CalendarRole.VIEWER);
        assertRemoveStatus(409, OWNER, OWNER);
        assertNull(fixtures.findMembership(calendar, OWNER)
                .orElseThrow().getDeletedAt());
    }

    // X10
    @Test
    void editorTargetingOwnerIsForbidden() {
        fixtures.addMember(calendar, "editor", CalendarRole.EDITOR);
        assertRemoveStatus(403, "editor", OWNER);
    }

    // X11
    @Test
    void ownerRemovesViewerAndRowIsKept() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        remove(OWNER, BOB);
        assertEquals(List.of(OWNER), listedUserIds());
        assertNotNull(fixtures.findMembership(calendar, BOB)
                .orElseThrow().getDeletedAt());
    }

    // X12
    @Test
    void removedEditorLosesAccess() {
        fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        remove(OWNER, BOB);
        assertStatus(403, () -> sharingService.getMembers(BOB, calendar.getId()));
    }

    // X13
    @Test
    void ownerRevokesPendingInvitation() {
        fixtures.invite(calendar, BOB, CalendarRole.VIEWER);
        remove(OWNER, BOB);
        assertEquals(List.of(OWNER), listedUserIds());
    }

    // X14
    @Test
    void editorLeaves() {
        fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        remove(BOB, BOB);
        assertEquals(List.of(OWNER), listedUserIds());
    }

    // X15
    @Test
    void viewerLeaves() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        remove(BOB, BOB);
        assertEquals(List.of(OWNER), listedUserIds());
    }

    // X16
    @Test
    void pendingInviteeDeclines() {
        fixtures.invite(calendar, BOB, CalendarRole.EDITOR);
        remove(BOB, BOB);
        assertEquals(List.of(OWNER), listedUserIds());
    }

    // X17
    @Test
    void neverAMemberIsNotFound() {
        assertRemoveStatus(404, OWNER, "nobody");
    }

    // X18
    @Test
    void removingTwiceIsNotFound() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        remove(OWNER, BOB);
        assertRemoveStatus(404, OWNER, BOB);
    }

    // X19: a stranger "leaving" only learns about themselves.
    @Test
    void strangerRemovingThemselvesIsNotFound() {
        assertRemoveStatus(404, STRANGER, STRANGER);
    }

    // X20
    @Test
    void memberOfAnotherCalendarIsNotFoundAndUntouched() {
        CalendarEntity other = fixtures.createCalendar("other-owner");
        fixtures.addMember(other, BOB, CalendarRole.VIEWER);
        assertRemoveStatus(404, OWNER, BOB);
        assertNull(fixtures.findMembership(other, BOB).orElseThrow().getDeletedAt());
    }

    // X21
    @Test
    void removedMemberCanBeReinvited() {
        CalendarMembershipEntity bob =
                fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        remove(OWNER, BOB);
        fixtures.invite(calendar, BOB, CalendarRole.VIEWER);

        assertEquals(1, fixtures.membershipRowCount(calendar));
        CalendarMembershipEntity row =
                fixtures.findMembership(calendar, BOB).orElseThrow();
        assertEquals(bob.getId(), row.getId());
        assertEquals(MembershipStatus.PENDING, row.getStatus());
        assertNull(row.getDeletedAt());
    }

    // X22
    @Test
    void missingCalendarTakesPrecedenceOverForbidden() {
        assertStatus(404,
                () -> sharingService.removeMember(STRANGER, "missing", BOB));
    }

    // X23: a non-owner cannot probe which users are members.
    @Test
    void forbiddenTakesPrecedenceOverUnknownMember() {
        assertRemoveStatus(403, STRANGER, "nobody");
    }
}
