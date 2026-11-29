package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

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
 * White-box MC/DC tests for {@link CalendarPermissionService}. Labels (PD1
 * to PD7) and condition letters match the {@code // PDn} comments in the
 * class.
 *
 * <p>Masking MC/DC is used: "-" means the condition is not evaluated. PM1
 * is the baseline, chosen so every condition is evaluated: an active editor
 * with {@code requireRole(EDITOR)}, which takes the membership lookup (O=F)
 * and the grants check. PD2 and PD3 are each used from two places,
 * {@code requireRole} and {@code findRole(String, String)}, and are covered
 * at both.
 *
 * <pre>
 * Test | Decision          | Values                      | Outcome          | Shows
 * -----+-------------------+-----------------------------+------------------+--------------
 * PM1  | all               | R,A,B,O=F; P,M,G=T          | allowed, EDITOR  | baseline
 * PM2  | PD1               | R=T                         | IllegalArgument  | R (PM2/PM1)
 * PM3  | PD2 requireRole   | A=T B=-                     | 401              | A (PM3/PM1)
 * PM4  | PD2 requireRole   | A=F B=T                     | 401              | B (PM4/PM1)
 * PM5  | PD3 requireRole   | P=F                         | 404              | P (PM5/PM1)
 * PM6  | PD4               | O=T (no membership row)     | OWNER, no lookup | O (PM6/PM1)
 * PM7  | PD5               | M=F (stranger)              | 403              | M (PM7/PM1)
 * PM8  | PD5               | M=F (PENDING row)           | 403              | ACTIVE filter
 * PM9  | PD5               | M=F (removed row)           | 403              | removed filter
 * PM10 | PD6               | M=T G=F (VIEWER)            | 403              | G (PM10/PM1)
 * PM11 | PD2 findRole      | A=T B=-                     | empty            | A, second site
 * PM12 | PD2 findRole      | A=F B=T                     | empty            | B, second site
 * PM13 | PD3 findRole      | P=F                         | empty            | P, second site
 * PM14 | PD7 hasRole       | RP=F G=- (stranger)         | false            | RP (PM14/PM15)
 * PM15 | PD7 hasRole       | RP=T G=T (editor, canEdit)  | true             | baseline
 * PM16 | PD7 hasRole       | RP=T G=F (viewer, canEdit)  | false            | G (PM16/PM15)
 * </pre>
 */
@SpringBootTest
class CalendarPermissionMcdcTest {

    private static final String OWNER = "owner";
    private static final String EDITOR = "editor";
    private static final String VIEWER = "viewer";
    private static final String PENDING = "pending";
    private static final String REMOVED = "removed";
    private static final String STRANGER = "stranger";

    @Autowired
    private CalendarPermissionService permissions;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;

    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, EDITOR, CalendarRole.EDITOR);
        fixtures.addMember(calendar, VIEWER, CalendarRole.VIEWER);
        fixtures.invite(calendar, PENDING, CalendarRole.EDITOR);
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, REMOVED, CalendarRole.EDITOR);
        fixtures.removeMember(removed);
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    private void requireRole(String userId, CalendarRole required) {
        permissions.requireRole(userId, calendar.getId(), required);
    }

    /**
     * PM1. Baseline: R=F, A=F, B=F, P=T, O=F (so the lookup runs), M=T,
     * G=T. Allowed, and the effective role is EDITOR.
     */
    @Test
    void pm1_baseline_activeEditorRequiresEditor() {
        requireRole(EDITOR, CalendarRole.EDITOR);
        assertEquals(Optional.of(CalendarRole.EDITOR),
                permissions.findRole(EDITOR, calendar.getId()));
    }

    /** PM2. PD1: R=T (null required role), so IllegalArgumentException. Pair: PM1. */
    @Test
    void pm2_pd1_nullRequiredRole() {
        assertThrows(IllegalArgumentException.class,
                () -> requireRole(EDITOR, null));
    }

    /** PM3. PD2 in requireRole: A=T (null user), B not evaluated, so 401. Pair: PM1. */
    @Test
    void pm3_pd2_requireRole_nullUser() {
        assertStatus(401, () -> requireRole(null, CalendarRole.VIEWER));
    }

    /** PM4. PD2 in requireRole: A=F, B=T (blank user), so 401. Pair: PM1. */
    @Test
    void pm4_pd2_requireRole_blankUser() {
        assertStatus(401, () -> requireRole("  ", CalendarRole.VIEWER));
    }

    /** PM5. PD3 in requireRole: P=F (no such calendar), so 404. Pair: PM1. */
    @Test
    void pm5_pd3_requireRole_calendarMissing() {
        assertStatus(404, () -> permissions.requireRole(
                EDITOR, "missing", CalendarRole.VIEWER));
    }

    /**
     * PM6. PD4: O=T. The owner has no membership row, yet the role is OWNER
     * and even OWNER is granted, so the role came from PD4 and not from a
     * lookup. Pair: PM1, where O=F and the lookup supplies EDITOR.
     */
    @Test
    void pm6_pd4_ownerWithoutMembershipRow() {
        assertEquals(Optional.of(CalendarRole.OWNER),
                permissions.findRole(OWNER, calendar.getId()));
        requireRole(OWNER, CalendarRole.OWNER);
    }

    /** PM7. PD5: M=F (stranger, no row at all), so 403. Pair: PM1. */
    @Test
    void pm7_pd5_stranger() {
        assertStatus(403, () -> requireRole(STRANGER, CalendarRole.VIEWER));
    }

    /**
     * PM8. PD5: M=F because the row is PENDING, which the ACTIVE-only lookup
     * excludes. This is the status condition of the retired D5. The role on
     * the row is EDITOR, so only the status makes the difference from PM1.
     */
    @Test
    void pm8_pd5_pendingRow() {
        assertStatus(403, () -> requireRole(PENDING, CalendarRole.VIEWER));
    }

    /** PM9. PD5: M=F because the row was removed (soft-deleted), so 403. */
    @Test
    void pm9_pd5_removedRow() {
        assertStatus(403, () -> requireRole(REMOVED, CalendarRole.VIEWER));
    }

    /** PM10. PD6: M=T, G=F (VIEWER does not grant EDITOR), so 403. Pair for G: PM1. */
    @Test
    void pm10_pd6_roleTooLow() {
        assertStatus(403, () -> requireRole(VIEWER, CalendarRole.EDITOR));
    }

    /** PM11. PD2 in findRole: A=T (null user), so empty with no exception. */
    @Test
    void pm11_pd2_findRole_nullUser() {
        assertEquals(Optional.empty(), permissions.findRole(null, calendar.getId()));
    }

    /** PM12. PD2 in findRole: A=F, B=T (blank user), so empty. */
    @Test
    void pm12_pd2_findRole_blankUser() {
        assertEquals(Optional.empty(), permissions.findRole("  ", calendar.getId()));
    }

    /** PM13. PD3 in findRole: P=F (no such calendar), so empty, even for the owner's ID. */
    @Test
    void pm13_pd3_findRole_calendarMissing() {
        assertEquals(Optional.empty(), permissions.findRole(OWNER, "missing"));
    }

    /** PM14. PD7: RP=F (stranger has no role), G not evaluated, so false. Pair: PM15. */
    @Test
    void pm14_pd7_noRole() {
        assertFalse(permissions.canViewCalendar(STRANGER, calendar.getId()));
    }

    /** PM15. PD7: RP=T, G=T (EDITOR grants EDITOR), so true. */
    @Test
    void pm15_pd7_roleGrants() {
        assertTrue(permissions.canEditCalendar(EDITOR, calendar.getId()));
    }

    /** PM16. PD7: RP=T, G=F (VIEWER does not grant EDITOR), so false. Pair for G: PM15. */
    @Test
    void pm16_pd7_roleDoesNotGrant() {
        assertFalse(permissions.canEditCalendar(VIEWER, calendar.getId()));
    }
}
