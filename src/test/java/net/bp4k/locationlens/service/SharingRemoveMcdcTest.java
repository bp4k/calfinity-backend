package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * White-box MC/DC tests for {@link SharingService#removeMember}.
 *
 * <p>D20 to D22 are new in this method. D1 ({@code requireUserId}) and D2
 * ({@code findActiveCalendar}) are shared helpers; Z2 to Z4 cover them again
 * from this method, to show they are actually called here. Labels match the
 * {@code // Dn} comments in {@code SharingService}.
 *
 * <p>Masking MC/DC is used. "-" means the condition is not evaluated: for
 * {@code ||} when the first condition is T, and for D20's {@code &&} when NO
 * is F (the caller is the owner, so NS is never checked). Z1 is the
 * baseline, where every guard passes.
 *
 * <pre>
 * Test | Decision | Values                         | Outcome          | Shows
 * -----+----------+--------------------------------+------------------+-------------
 * Z1   | all      | A,B=F P=T NO=F NS=- T=F M=T     | 204, soft-deleted| baseline
 * Z2   | D1       | A=T B=-                        | 401              | A (Z2/Z1)
 * Z3   | D1       | A=F B=T                        | 401              | B (Z3/Z1)
 * Z4   | D2       | P=F                            | 404              | P (Z4/Z1)
 * Z5   | D20      | NO=T NS=F (member leaves)      | allowed          | NS (Z5/Z6)
 * Z6   | D20      | NO=T NS=T (removes someone else)| 403             | NO (Z6/Z1)
 * Z7   | D21      | T=T (owner removes themselves) | 409              | T (Z7/Z1)
 * Z8   | D22      | M=F (never a member)           | 404              | M (Z8/Z1)
 * Z9   | D22      | M=F (row already removed)      | 404              | removed-row filter
 * </pre>
 */
@SpringBootTest
class SharingRemoveMcdcTest {

    private static final String OWNER = "owner";
    private static final String BOB = "bob";
    private static final String VIEWER = "viewer";

    @Autowired
    private SharingService sharingService;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, BOB, CalendarRole.EDITOR);
    }

    private void remove(String caller, String memberId) {
        sharingService.removeMember(caller, calendar.getId(), memberId);
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    /** Checks the row was soft-deleted: it still exists, with deletedAt set. */
    private void assertSoftDeleted(String userId) {
        CalendarMembershipEntity row =
                fixtures.findMembership(calendar, userId).orElseThrow();
        assertNotNull(row.getDeletedAt());
    }

    /**
     * Z1. Baseline: A=F, B=F, P=T, NO=F (the owner, so NS is not evaluated),
     * T=F, M=T. The member's row is soft-deleted.
     */
    @Test
    void z1_baseline_ownerRemovesMember() {
        remove(OWNER, BOB);
        assertSoftDeleted(BOB);
    }

    /** Z2. D1: A=T (null caller), B not evaluated, so 401. Pair for A: Z1. */
    @Test
    void z2_d1_nullCaller() {
        assertStatus(401, () -> remove(null, BOB));
    }

    /** Z3. D1: A=F, B=T (blank caller), so 401. Pair for B: Z1. */
    @Test
    void z3_d1_blankCaller() {
        assertStatus(401, () -> remove("  ", BOB));
    }

    /** Z4. D2: P=F (no such calendar), so 404. Pair for P: Z1. */
    @Test
    void z4_d2_calendarMissing() {
        assertStatus(404, () -> sharingService.removeMember(OWNER, "missing", BOB));
    }

    /**
     * Z5. D20: NO=T (the caller is not the owner), NS=F (they are removing
     * themselves), so the decision is false and the call is allowed.
     * Pair for NS: Z6.
     */
    @Test
    void z5_d20_memberRemovesThemselves() {
        remove(BOB, BOB);
        assertSoftDeleted(BOB);
    }

    /**
     * Z6. D20: NO=T, NS=T (a viewer removing someone else), so 403.
     * Pair for NO: Z1, where NO=F and NS is masked. Pair for NS: Z5.
     */
    @Test
    void z6_d20_nonOwnerRemovesSomeoneElse() {
        fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);
        assertStatus(403, () -> remove(VIEWER, BOB));
    }

    /** Z7. D21: T=T (the owner removes themselves, the final owner), so 409. Pair: Z1. */
    @Test
    void z7_d21_targetIsOwner() {
        assertStatus(409, () -> remove(OWNER, OWNER));
    }

    /** Z8. D22: M=F (target was never a member), so 404. Pair for M: Z1. */
    @Test
    void z8_d22_neverAMember() {
        assertStatus(404, () -> remove(OWNER, "nobody"));
    }

    /**
     * Z9. D22: M=F because the row exists but was already removed. This
     * shows the lookup excludes soft-deleted rows, so a second removal gets
     * 404.
     */
    @Test
    void z9_d22_alreadyRemoved() {
        remove(OWNER, BOB);
        assertStatus(404, () -> remove(OWNER, BOB));
    }
}
