package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * Black-box tests of {@link SharingService#getMembers}. Test IDs (S1 to S19)
 * match the approved test plan.
 */
@SpringBootTest
class SharingServiceTest {

    private static final String OWNER = "owner";
    private static final String EDITOR = "editor";
    private static final String VIEWER = "viewer";
    private static final String STRANGER = "stranger";

    @Autowired
    private SharingService sharingService;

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

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    private static List<String> userIds(List<MembershipResponse> members) {
        return members.stream().map(MembershipResponse::userId).toList();
    }

    private static MembershipResponse find(
            List<MembershipResponse> members, String userId) {
        return members.stream()
                .filter(member -> member.userId().equals(userId))
                .findFirst()
                .orElseThrow(() -> new AssertionError(userId + " not listed"));
    }

    // S1
    @Test
    void nullUserIsUnauthorized() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        assertStatus(401, () -> sharingService.getMembers(null, calendar.getId()));
    }

    // S2
    @Test
    void blankUserIsUnauthorized() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        assertStatus(401, () -> sharingService.getMembers("  ", calendar.getId()));
    }

    // S3
    @Test
    void missingCalendarIsNotFound() {
        assertStatus(404, () -> sharingService.getMembers(OWNER, "missing"));
    }

    // S4
    @Test
    void deletedCalendarIsNotFound() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.deleteCalendar(calendar);
        assertStatus(404, () -> sharingService.getMembers(OWNER, calendar.getId()));
    }

    // S5
    @Test
    void calendarWithoutMembersListsOnlyOwner() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(1, members.size());
        assertEquals(OWNER, members.get(0).userId());
        assertEquals(CalendarRole.OWNER, members.get(0).role());
        assertEquals(MembershipStatus.ACTIVE, members.get(0).status());
    }

    // S6
    @Test
    void ownerFirstThenMembersOldestFirst() throws InterruptedException {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        // Short pauses give each membership a distinct createdAt.
        fixtures.addMember(calendar, "member-b", CalendarRole.VIEWER);
        Thread.sleep(5);
        fixtures.addMember(calendar, "member-a", CalendarRole.EDITOR);
        Thread.sleep(5);
        fixtures.invite(calendar, "member-c", CalendarRole.VIEWER);

        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(List.of(OWNER, "member-b", "member-a", "member-c"),
                userIds(members));
    }

    // S7
    @Test
    void ownerSeesEditorsAndViewersWithRoles() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, EDITOR, CalendarRole.EDITOR);
        fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);

        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(3, members.size());
        assertEquals(CalendarRole.EDITOR, find(members, EDITOR).role());
        assertEquals(MembershipStatus.ACTIVE, find(members, EDITOR).status());
        assertEquals(CalendarRole.VIEWER, find(members, VIEWER).role());
        assertEquals(MembershipStatus.ACTIVE, find(members, VIEWER).status());
    }

    // S8
    @Test
    void editorSeesSameListAsOwner() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, EDITOR, CalendarRole.EDITOR);
        fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);

        assertEquals(sharingService.getMembers(OWNER, calendar.getId()),
                sharingService.getMembers(EDITOR, calendar.getId()));
    }

    // S9
    @Test
    void viewerIsForbidden() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);
        assertStatus(403, () -> sharingService.getMembers(VIEWER, calendar.getId()));
    }

    // S10
    @Test
    void nonMemberIsForbidden() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        assertStatus(403,
                () -> sharingService.getMembers(STRANGER, calendar.getId()));
    }

    // S11
    @Test
    void pendingInvitationsAreListedAsPending() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, EDITOR, CalendarRole.EDITOR);
        fixtures.invite(calendar, "invitee", CalendarRole.VIEWER);

        for (String caller : List.of(OWNER, EDITOR)) {
            MembershipResponse invitee = find(
                    sharingService.getMembers(caller, calendar.getId()),
                    "invitee");
            assertEquals(MembershipStatus.PENDING, invitee.status());
            assertEquals(CalendarRole.VIEWER, invitee.role());
        }
    }

    // S12
    @Test
    void pendingEditorIsForbidden() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.invite(calendar, EDITOR, CalendarRole.EDITOR);
        assertStatus(403, () -> sharingService.getMembers(EDITOR, calendar.getId()));
    }

    // S13
    @Test
    void removedMembersAreNotListed() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);
        fixtures.removeMember(removed);

        assertEquals(List.of(OWNER),
                userIds(sharingService.getMembers(OWNER, calendar.getId())));
    }

    // S14
    @Test
    void removedEditorIsForbidden() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        CalendarMembershipEntity editor =
                fixtures.addMember(calendar, EDITOR, CalendarRole.EDITOR);
        fixtures.removeMember(editor);
        assertStatus(403, () -> sharingService.getMembers(EDITOR, calendar.getId()));
    }

    // S15
    @Test
    void ownerWithStrayMembershipIsListedOnceAsOwner() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, OWNER, CalendarRole.EDITOR);

        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(List.of(OWNER), userIds(members));
        assertEquals(CalendarRole.OWNER, members.get(0).role());
    }

    // S16
    @Test
    void membersOfOtherCalendarsAreExcluded() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        CalendarEntity other = fixtures.createCalendar("other-owner");
        fixtures.addMember(other, VIEWER, CalendarRole.VIEWER);

        assertEquals(List.of(OWNER),
                userIds(sharingService.getMembers(OWNER, calendar.getId())));
    }

    // S17
    @Test
    void ownerJoinedAtIsCalendarCreation() {
        CalendarEntity calendar = fixtures.createCalendar(OWNER);
        MembershipResponse owner =
                sharingService.getMembers(OWNER, calendar.getId()).get(0);
        assertEquals(fixtures.reload(calendar).getCreatedAt(), owner.joinedAt());
    }

    // S18
    @Test
    void unauthenticatedTakesPrecedenceOverMissingCalendar() {
        assertStatus(401, () -> sharingService.getMembers(" ", "missing"));
    }

    // S19
    @Test
    void missingCalendarTakesPrecedenceOverForbidden() {
        assertStatus(404, () -> sharingService.getMembers(STRANGER, "missing"));
    }
}
