package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.support.SharingFixtures;

/**
 * Black-box tests of {@link CalendarPermissionService}. Test IDs Q1 to Q14
 * match the approved plan.
 */
@SpringBootTest
class CalendarPermissionServiceTest {

    private static final String OWNER = "owner";

    @Autowired
    private CalendarPermissionService permissions;

    @Autowired
    private SharingService sharingService;

    @Autowired
    private SharingFixtures fixtures;

    private CalendarEntity calendar;

    /** One user of each kind on the same calendar, used by Q1 to Q6. */
    @BeforeEach
    void setUp() {
        fixtures.clear();
        calendar = fixtures.createCalendar(OWNER);
        fixtures.addMember(calendar, "editor", CalendarRole.EDITOR);
        fixtures.addMember(calendar, "viewer", CalendarRole.VIEWER);
        fixtures.invite(calendar, "pending", CalendarRole.EDITOR);
        CalendarMembershipEntity removed =
                fixtures.addMember(calendar, "removed", CalendarRole.EDITOR);
        fixtures.removeMember(removed);
    }

    private static void assertStatus(int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
    }

    /** 0 means the call must succeed; anything else is the expected status. */
    private void assertRequireRole(
            int expected, String userId, CalendarRole required) {
        Executable call = () -> permissions.requireRole(
                userId, calendar.getId(), required);
        if (expected == 0) {
            assertDoesNotThrow(call);
        } else {
            assertStatus(expected, call);
        }
    }

    // Q1 to Q6: the role matrix. "NONE" means no effective role.
    @ParameterizedTest(name = "{0}: role={1} view={2} edit={3} manage={4}")
    @CsvSource({
        // user,    role,   view,  edit,  manage, req VIEWER, req EDITOR, req OWNER
        "owner,     OWNER,  true,  true,  true,   0,   0,   0",   // Q1
        "editor,    EDITOR, true,  true,  false,  0,   0,   403", // Q2
        "viewer,    VIEWER, true,  false, false,  0,   403, 403", // Q3
        "pending,   NONE,   false, false, false,  403, 403, 403", // Q4
        "removed,   NONE,   false, false, false,  403, 403, 403", // Q5
        "stranger,  NONE,   false, false, false,  403, 403, 403", // Q6
    })
    void roleMatrix(String userId, String role,
            boolean view, boolean edit, boolean manage,
            int requireViewer, int requireEditor, int requireOwner) {
        Optional<CalendarRole> expectedRole = role.equals("NONE")
                ? Optional.empty()
                : Optional.of(CalendarRole.valueOf(role));
        assertEquals(expectedRole, permissions.findRole(userId, calendar.getId()));
        assertEquals(view, permissions.canViewCalendar(userId, calendar.getId()));
        assertEquals(edit, permissions.canEditCalendar(userId, calendar.getId()));
        assertEquals(manage, permissions.canManageMembers(userId, calendar.getId()));
        assertRequireRole(requireViewer, userId, CalendarRole.VIEWER);
        assertRequireRole(requireEditor, userId, CalendarRole.EDITOR);
        assertRequireRole(requireOwner, userId, CalendarRole.OWNER);
    }

    // Q7
    @Test
    void nullOrBlankUserHasNoPermissions() {
        for (String userId : new String[] {null, "  "}) {
            assertEquals(Optional.empty(),
                    permissions.findRole(userId, calendar.getId()));
            assertFalse(permissions.canViewCalendar(userId, calendar.getId()));
            assertFalse(permissions.canEditCalendar(userId, calendar.getId()));
            assertFalse(permissions.canManageMembers(userId, calendar.getId()));
            assertRequireRole(401, userId, CalendarRole.VIEWER);
        }
    }

    // Q8
    @Test
    void missingCalendarGrantsNothing() {
        assertEquals(Optional.empty(), permissions.findRole(OWNER, "missing"));
        assertFalse(permissions.canViewCalendar(OWNER, "missing"));
        assertFalse(permissions.canEditCalendar(OWNER, "missing"));
        assertFalse(permissions.canManageMembers(OWNER, "missing"));
        assertStatus(404, () -> permissions.requireRole(
                OWNER, "missing", CalendarRole.VIEWER));
    }

    // Q9
    @Test
    void deletedCalendarGrantsNothingEvenToOwner() {
        fixtures.deleteCalendar(calendar);
        assertFalse(permissions.canViewCalendar(OWNER, calendar.getId()));
        assertFalse(permissions.canManageMembers(OWNER, calendar.getId()));
        assertRequireRole(404, OWNER, CalendarRole.VIEWER);
    }

    // Q10
    @Test
    void ownerWithStrayMembershipRowIsStillOwner() {
        fixtures.addMember(calendar, OWNER, CalendarRole.VIEWER);
        assertEquals(Optional.of(CalendarRole.OWNER),
                permissions.findRole(OWNER, calendar.getId()));
        assertTrue(permissions.canManageMembers(OWNER, calendar.getId()));
    }

    // Q11
    @Test
    void nullRequiredRoleIsAProgrammingError() {
        assertThrows(IllegalArgumentException.class,
                () -> permissions.requireRole(OWNER, calendar.getId(), null));
    }

    // Q12
    @Test
    void unauthenticatedTakesPrecedenceOverMissingCalendar() {
        assertStatus(401, () -> permissions.requireRole(
                "  ", "missing", CalendarRole.VIEWER));
    }

    // Q13
    @Test
    void missingCalendarTakesPrecedenceOverForbidden() {
        assertStatus(404, () -> permissions.requireRole(
                "stranger", "missing", CalendarRole.VIEWER));
    }

    // Q14
    @Test
    void roleChangeTakesEffectImmediately() {
        assertFalse(permissions.canEditCalendar("viewer", calendar.getId()));
        sharingService.changeMemberRole(
                OWNER, calendar.getId(), "viewer", CalendarRole.EDITOR);
        assertTrue(permissions.canEditCalendar("viewer", calendar.getId()));
    }
}
