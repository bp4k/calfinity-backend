package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * White-box MC/DC tests for {@link SharingService#inviteMember}.
 *
 * <p>Decision labels (D8 to D17) and condition letters match the
 * {@code // Dn} comments in {@code SharingService}. D1 ({@code requireUserId})
 * and D2 ({@code findActiveCalendar}) are shared with {@code getMembers} and
 * covered by {@code SharingServiceMcdcTest}. D17 (the concurrent duplicate)
 * cannot be triggered through the real database and is covered by
 * {@code SharingServiceRaceTest} (N15).
 *
 * <p>Masking MC/DC is used, because {@code ||} short-circuits: "-" means the
 * condition is not evaluated. N4 is the baseline, where every decision is
 * false and the invite succeeds. Each other row flips exactly one condition
 * relative to its pair and changes the outcome.
 *
 * <pre>
 * Test | Decision  | Values             | Outcome           | Shows
 * -----+-----------+--------------------+-------------------+------------
 * N1   | D8        | Q=T                | 400               | Q (N1/N4)
 * N2   | D9        | A=T B=-            | 400               | A (N2/N4)
 * N3   | D9        | A=F B=T            | 400               | B (N3/N4)
 * N4   | D8-D16    | all false          | 201 PENDING       | baseline
 * N5   | D10       | L=T R=-            | 400               | L (N5/N4)
 * N6   | D10       | L=F R=T            | 400               | R (N6/N4)
 * N7   | D10       | 254 chars: L=F R=F | passes (then 404) | boundary
 * N8   | D11       | N=T O=-            | 400               | N (N8/N4)
 * N9   | D11       | N=F O=T            | 400               | O (N9/N4)
 * N10  | PD6 (D12) | not owner          | 403               | owner check (N10/N4)
 * N11  | D13       | U=F                | 404               | U (N11/N4)
 * N12  | D14       | S=T                | 400               | S (N12/N4)
 * N13  | D15,D16   | E=T X=T            | 409               | E (N13/N4), X (N13/N14)
 * N14  | D15,D16   | E=T X=F            | 201, row reused   |
 * </pre>
 */
@SpringBootTest
class SharingInviteMcdcTest {

    private static final String OWNER = "owner";
    private static final String OWNER_EMAIL = "owner@example.com";
    private static final String BOB = "bob";
    private static final String BOB_EMAIL = "bob@example.com";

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

    private MembershipResponse invite(
            String caller, String email, CalendarRole role) {
        return sharingService.inviteMember(caller, calendar.getId(),
                new InviteMemberRequest(email, role));
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    /** N1. D8: Q=T (no request body), so 400. Pair for Q: N4. */
    @Test
    void n1_d8_nullRequest() {
        assertStatus(400,
                () -> sharingService.inviteMember(OWNER, calendar.getId(), null));
    }

    /** N2. D9: A=T (null email), B not evaluated, so 400. Pair for A: N4. */
    @Test
    void n2_d9_nullEmail() {
        assertStatus(400, () -> invite(OWNER, null, CalendarRole.VIEWER));
    }

    /** N3. D9: A=F, B=T (whitespace-only email), so 400. Pair for B: N4. */
    @Test
    void n3_d9_blankEmail() {
        assertStatus(400, () -> invite(OWNER, "   ", CalendarRole.VIEWER));
    }

    /**
     * N4. Baseline: Q, A, B, L, R, N, O, W, S and E are all F, and U is T.
     * The invite succeeds with a new PENDING row.
     */
    @Test
    void n4_baseline_validInvite() {
        MembershipResponse invited = invite(OWNER, BOB_EMAIL, CalendarRole.EDITOR);
        assertEquals(BOB, invited.userId());
        assertEquals(CalendarRole.EDITOR, invited.role());
        assertEquals(MembershipStatus.PENDING, invited.status());
    }

    /**
     * N5. D10: L=T (255 characters), R not evaluated, so 400. The address
     * would otherwise match the pattern, so L alone decides. Pair for L: N4.
     */
    @Test
    void n5_d10_tooLong() {
        String email = "a".repeat(243) + "@example.com"; // 255 characters
        assertStatus(400, () -> invite(OWNER, email, CalendarRole.VIEWER));
    }

    /** N6. D10: L=F, R=T (no "@"), so 400. Pair for R: N4. */
    @Test
    void n6_d10_malformed() {
        assertStatus(400, () -> invite(OWNER, "no-at-sign", CalendarRole.VIEWER));
    }

    /**
     * N7. D10 boundary (beyond MC/DC): exactly 254 characters gives L=F and
     * R=F, so validation passes. The address is unregistered, so the next
     * check (D13) answers 404, not 400.
     */
    @Test
    void n7_d10_exactlyMaxLength() {
        String email = "a".repeat(242) + "@example.com"; // 254 characters
        assertStatus(404, () -> invite(OWNER, email, CalendarRole.VIEWER));
    }

    /** N8. D11: N=T (null role), O not evaluated, so 400. Pair for N: N4. */
    @Test
    void n8_d11_nullRole() {
        assertStatus(400, () -> invite(OWNER, BOB_EMAIL, null));
    }

    /** N9. D11: N=F, O=T (OWNER role), so 400. Pair for O: N4. */
    @Test
    void n9_d11_ownerRole() {
        assertStatus(400, () -> invite(OWNER, BOB_EMAIL, CalendarRole.OWNER));
    }

    /**
     * N10. The owner-only check (originally D12) is now
     * {@code CalendarPermissionService.requireRole(OWNER)}: a stranger has no
     * role (PD5: M=F), so 403. Pair: N4. PD4 to PD6 are covered directly by
     * {@code CalendarPermissionMcdcTest}.
     */
    @Test
    void n10_d12_notOwner() {
        assertStatus(403, () -> invite("stranger", BOB_EMAIL, CalendarRole.VIEWER));
    }

    /** N11. D13: U=F (unregistered email), so 404. Pair for U: N4. */
    @Test
    void n11_d13_unknownEmail() {
        assertStatus(404,
                () -> invite(OWNER, "nobody@example.com", CalendarRole.VIEWER));
    }

    /** N12. D14: S=T (the owner's own email), so 400. Pair for S: N4. */
    @Test
    void n12_d14_selfInvite() {
        assertStatus(400, () -> invite(OWNER, OWNER_EMAIL, CalendarRole.EDITOR));
    }

    /**
     * N13. D15: E=T (row exists). D16: X=T (row not removed), so 409.
     * Pair for E: N4 (E=F). Pair for X: N14 (X=F).
     */
    @Test
    void n13_d16_existingActiveMember() {
        fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
        assertStatus(409, () -> invite(OWNER, BOB_EMAIL, CalendarRole.EDITOR));
    }

    /**
     * N14. D15: E=T. D16: X=F (row was removed), so the row is reused:
     * PENDING again, with the new role, and still a single row.
     */
    @Test
    void n14_d16_removedMemberRowReused() {
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
        fixtures.removeMember(removed);

        MembershipResponse invited = invite(OWNER, BOB_EMAIL, CalendarRole.VIEWER);
        assertEquals(MembershipStatus.PENDING, invited.status());
        assertEquals(CalendarRole.VIEWER, invited.role());
        assertEquals(1, fixtures.membershipRowCount(calendar));
    }
}
