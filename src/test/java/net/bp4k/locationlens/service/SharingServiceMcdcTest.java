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
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * White-box MC/DC tests for {@link SharingService#getMembers}.
 *
 * <p>Decision labels (D1 to D7) and condition letters match the
 * {@code // Dn} comments in {@code SharingService}. Because {@code ||}
 * short-circuits, masking MC/DC is used: "-" means the condition is not
 * evaluated. For each condition, the listed pair differs only in that
 * condition and has opposite outcomes.
 *
 * <pre>
 * Test | Decision | Values            | Outcome            | Shows
 * -----+----------+-------------------+--------------------+-----------
 * M1   | D1       | A=T B=-           | 401                | A (M1/M3)
 * M2   | D1       | A=F B=T           | 401                | B (M2/M3)
 * M3   | D1       | A=F B=F           | continues          |
 * M4   | D2       | P=F               | 404                | P (M4/M3)
 * M5   | D3       | O=T               | allowed            | O (M5/M6)
 * M6   | D3,D4    | O=F M=F           | 403                | M (M6/M9)
 * M7   | D5       | C=T E=-           | 403                | C (M7/M9)
 * M8   | D5       | C=F E=T           | 403                | E (M8/M9)
 * M9   | D5       | C=F E=F           | allowed            |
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
     * M5. D3: O=T (caller is the owner), so the call returns without a
     * membership lookup. The owner has no membership row here, so a lookup
     * would have failed with 403. Pair for O: M6.
     */
    @Test
    void m5_d3_callerIsOwner() {
        assertEquals(List.of(OWNER), userIdsSeenBy(OWNER));
    }

    /**
     * M6. D3: O=F. D4: M=F (no membership row), so 403.
     * Pair for O: M5. Pair for M: M9 (M=T).
     */
    @Test
    void m6_d4_noMembership() {
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /**
     * M7. D5: C=T (PENDING), E not evaluated, so 403. The role is EDITOR, so
     * C is the only difference from M9. Pair for C: M9.
     */
    @Test
    void m7_d5_pendingEditor() {
        fixtures.invite(calendar, MEMBER, CalendarRole.EDITOR);
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /** M8. D5: C=F (ACTIVE), E=T (VIEWER), so 403. Pair for E: M9. */
    @Test
    void m8_d5_activeViewer() {
        fixtures.addMember(calendar, MEMBER, CalendarRole.VIEWER);
        assertStatus(403, () -> sharingService.getMembers(MEMBER, calendar.getId()));
    }

    /** M9. D5: C=F (ACTIVE), E=F (EDITOR), so the decision is false: allowed. */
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
