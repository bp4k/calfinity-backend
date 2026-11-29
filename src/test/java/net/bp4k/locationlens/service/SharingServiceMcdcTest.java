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
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * White-box MC/DC tests for {@link SharingService#getMembers}.
 *
 * <p>Decision labels and condition letters match the {@code // Dn} comments
 * in {@code SharingService} and the {@code // PDn} comments in
 * {@code CalendarPermissionService}. Because {@code ||} short-circuits,
 * masking MC/DC is used: "-" means the condition is not evaluated. For each
 * condition, the listed pair differs only in that condition and has opposite
 * outcomes.
 *
 * <p>The member-list access check (originally D3 to D5 here) now goes
 * through {@code CalendarPermissionService.requireRole(EDITOR)}, so M5 to M9
 * use its labels PD4 to PD6. The pending case (M7) is no longer a separate
 * "status != ACTIVE" condition: the PD5 lookup only finds ACTIVE
 * memberships, so a pending editor gives M=F. The test method names keep
 * their original labels. {@code CalendarPermissionMcdcTest} covers PD1 to
 * PD7 directly.
 *
 * <pre>
 * Test | Decision | Values              | Outcome            | Shows
 * -----+----------+---------------------+--------------------+-----------
 * M1   | D1       | A=T B=-             | 401                | A (M1/M3)
 * M2   | D1       | A=F B=T             | 401                | B (M2/M3)
 * M3   | D1       | A=F B=F             | continues          |
 * M4   | D2       | P=F                 | 404                | P (M4/M3)
 * M5   | PD4      | O=T                 | allowed            | O (M5/M6)
 * M6   | PD4,PD5  | O=F M=F             | 403                | M (M6/M9)
 * M7   | PD5      | M=F (PENDING row)   | 403                | ACTIVE filter (M7/M9)
 * M8   | PD6      | M=T G=F (VIEWER)    | 403                | G (M8/M9)
 * M9   | PD6      | M=T G=T (EDITOR)    | allowed            |
 * M10  | D6       | L=F               | owner only         | L (M10/M11)
 * M11  | D6,D7    | L=T S=F           | member listed      | S (M11/M12)
 * M12  | D7       | S=T               | stray row skipped  |
 * </pre>
 */
@SpringBootTest
class SharingServiceMcdcTest {

    private static final String OWNER = "owner";
    private static final String MEMBER = "member";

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

    private List<String> userIdsSeenBy(String caller) {
        return sharingService.getMembers(caller, calendar.getId()).stream()
                .map(MembershipResponse::userId)
                .toList();
    }

    /** M1. D1: A=T (null user), B not evaluated, so 401. Pair for A: M3. */
    @Test
    void m1_d1_nullUser() {
        assertStatus(401, () -> sharingService.getMembers(null, calendar.getId()));
    }

    /** M2. D1: A=F, B=T (whitespace-only user), so 401. Pair for B: M3. */
    @Test
    void m2_d1_blankUser() {
        assertStatus(401, () -> sharingService.getMembers("   ", calendar.getId()));
    }

    /** M3. D1: A=F, B=F, so the decision is false and the call proceeds. */
    @Test
    void m3_d1_validUser() {
        assertEquals(List.of(OWNER), userIdsSeenBy(OWNER));
    }

    /** M4. D2: P=F (no such calendar), so 404. Pair for P: M3 (P=T). */
    @Test
    void m4_d2_calendarMissing() {
        assertStatus(404, () -> sharingService.getMembers(OWNER, "missing"));
    }

    /**
     * M5. PD4 (was D3): O=T (caller is the owner), so the role is OWNER
     * without a membership lookup. The owner has no membership row here, so a lookup
     * would have failed with 403. Pair for O: M6.
     */
    @Test
    void m5_d3_callerIsOwner() {
        assertEquals(List.of(OWNER), userIdsSeenBy(OWNER));
    }

    /**
     * M6. PD4 (was D3): O=F. PD5 (was D4): M=F (no membership row), so
     * 403.
     * Pair for O: M5. Pair for M: M9 (M=T).
     */
    @Test
    void m6_d4_noMembership() {
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /**
     * M7. PD5 (was D5, C=T): the row is PENDING, so the ACTIVE-only lookup
     * finds nothing (M=F) and the result is 403. The role is EDITOR, so the
     * status is the only difference from M9. Pair: M9.
     */
    @Test
    void m7_d5_pendingEditor() {
        fixtures.invite(calendar, MEMBER, CalendarRole.EDITOR);
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /** M8. PD6 (was D5, E=T): M=T (ACTIVE), G=F (VIEWER does not grant EDITOR), so 403. Pair for G: M9. */
    @Test
    void m8_d5_activeViewer() {
        fixtures.addMember(calendar, MEMBER, CalendarRole.VIEWER);
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /** M9. PD6 (was D5): M=T (ACTIVE), G=T (EDITOR grants EDITOR), so allowed. */
    @Test
    void m9_d5_activeEditor() {
        fixtures.addMember(calendar, MEMBER, CalendarRole.EDITOR);
        assertEquals(List.of(OWNER, MEMBER), userIdsSeenBy(MEMBER));
    }

    /** M10. D6: L=F on the first check (no rows), so only the owner. Pair: M11. */
    @Test
    void m10_d6_noRows() {
        assertEquals(List.of(OWNER), userIdsSeenBy(OWNER));
    }

    /** M11. D6: L=T. D7: S=F (another user's row), so it is listed. Pair for S: M12. */
    @Test
    void m11_d7_otherUsersRow() {
        fixtures.addMember(calendar, MEMBER, CalendarRole.VIEWER);
        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(List.of(OWNER, MEMBER),
                members.stream().map(MembershipResponse::userId).toList());
        assertEquals(CalendarRole.VIEWER, members.get(1).role());
        assertEquals(MembershipStatus.ACTIVE, members.get(1).status());
    }

    /** M12. D6: L=T. D7: S=T (the owner's own stray row), so it is skipped. */
    @Test
    void m12_d7_ownersStrayRow() {
        fixtures.addMember(calendar, OWNER, CalendarRole.EDITOR);
        List<MembershipResponse> members =
                sharingService.getMembers(OWNER, calendar.getId());
        assertEquals(1, members.size());
        assertEquals(CalendarRole.OWNER, members.get(0).role());
    }
}
