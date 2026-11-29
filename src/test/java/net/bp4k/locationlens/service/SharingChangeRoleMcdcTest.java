package net.bp4k.locationlens.service;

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
 * White-box MC/DC tests for {@link SharingService#changeMemberRole}.
 *
 * <p>D18 and D19 are new in this method. D1 ({@code requireUserId}), D11
 * ({@code requireInvitableRole}), D2 ({@code findActiveCalendar}) and the
 * owner-only check (originally D12, now
 * {@code CalendarPermissionService.requireRole(OWNER)}, PD4 to PD6) are
 * shared and already covered elsewhere. K2 to
 * K7 cover them again from this method, to show that each guard is
 * actually called here. Labels match the {@code // Dn} comments in
 * {@code SharingService}.
 *
 * <p>Masking MC/DC is used, because {@code ||} short-circuits: "-" means the
 * condition is not evaluated. K1 is the baseline, where every guard passes;
 * each other row flips one condition and changes the outcome.
 *
 * <pre>
 * Test | Decision | Values                          | Outcome        | Shows
 * -----+----------+---------------------------------+----------------+-----------
 * K1   | all      | A,B,N,O,W,T=F; P,M=T            | 200, changed   | baseline
 * K2   | D1       | A=T B=-                         | 401            | A (K2/K1)
 * K3   | D1       | A=F B=T                         | 401            | B (K3/K1)
 * K4   | D11      | N=T O=-                         | 400            | N (K4/K1)
 * K5   | D11      | N=F O=T                         | 400            | O (K5/K1)
 * K6   | D2       | P=F                             | 404            | P (K6/K1)
 * K7   | PD6(D12) | not owner                       | 403            | owner check (K7/K1)
 * K8   | D18      | T=T                             | 409            | T (K8/K1)
 * K9   | D19      | M=F (never a member)            | 404            | M (K9/K1)
 * K10  | D19      | M=F (row exists but is removed) | 404            | removed-row filter
 * </pre>
 */
@SpringBootTest
class SharingChangeRoleMcdcTest {

    private static final String OWNER = "owner";
    private static final String BOB = "bob";

    @Autowired
    private SharingService sharingService;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;
    private CalendarMembershipEntity bob;

    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
        bob = fixtures.addMember(calendar, BOB, CalendarRole.VIEWER);
    }

    private MembershipResponse change(
            String caller, String memberId, CalendarRole role) {
        return sharingService.changeMemberRole(
                caller, calendar.getId(), memberId, role);
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    /**
     * K1. Baseline: A, B, N, O, W and T are F, and P and M are T. The role
     * changes and the status stays ACTIVE.
     */
    @Test
    void k1_baseline_roleChanged() {
        MembershipResponse changed = change(OWNER, BOB, CalendarRole.EDITOR);
        assertEquals(CalendarRole.EDITOR, changed.role());
        assertEquals(MembershipStatus.ACTIVE, changed.status());
    }

    /** K2. D1: A=T (null caller), B not evaluated, so 401. Pair for A: K1. */
    @Test
    void k2_d1_nullCaller() {
        assertStatus(401, () -> change(null, BOB, CalendarRole.EDITOR));
    }

    /** K3. D1: A=F, B=T (blank caller), so 401. Pair for B: K1. */
    @Test
    void k3_d1_blankCaller() {
        assertStatus(401, () -> change("  ", BOB, CalendarRole.EDITOR));
    }

    /** K4. D11: N=T (null role), O not evaluated, so 400. Pair for N: K1. */
    @Test
    void k4_d11_nullRole() {
        assertStatus(400, () -> change(OWNER, BOB, null));
    }

    /** K5. D11: N=F, O=T (OWNER role, ownership transfer), so 400. Pair for O: K1. */
    @Test
    void k5_d11_ownerRole() {
        assertStatus(400, () -> change(OWNER, BOB, CalendarRole.OWNER));
    }

    /** K6. D2: P=F (no such calendar), so 404. Pair for P: K1. */
    @Test
    void k6_d2_calendarMissing() {
        assertStatus(404, () -> sharingService.changeMemberRole(
                OWNER, "missing", BOB, CalendarRole.EDITOR));
    }

    /**
     * K7. The owner-only check (originally D12, now requireRole(OWNER)): a
     * stranger has no role (PD5: M=F), so 403. Pair: K1.
     */
    @Test
    void k7_d12_notOwner() {
        assertStatus(403, () -> change("stranger", BOB, CalendarRole.EDITOR));
    }

    /** K8. D18: T=T (target is the owner, the final owner), so 409. Pair for T: K1. */
    @Test
    void k8_d18_targetIsOwner() {
        assertStatus(409, () -> change(OWNER, OWNER, CalendarRole.EDITOR));
    }

    /** K9. D19: M=F (target was never a member), so 404. Pair for M: K1. */
    @Test
    void k9_d19_neverAMember() {
        assertStatus(404, () -> change(OWNER, "nobody", CalendarRole.EDITOR));
    }

    /**
     * K10. D19: M=F because the row exists but is removed. This shows the
     * lookup excludes soft-deleted rows, so a removed member gets 404.
     */
    @Test
    void k10_d19_removedMember() {
        fixtures.removeMember(bob);
        assertStatus(404, () -> change(OWNER, BOB, CalendarRole.EDITOR));
    }
}
