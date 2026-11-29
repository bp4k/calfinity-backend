package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.InviteMemberRequest;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;

/**
 * N15: D17 of {@link SharingService#inviteMember}, the concurrent duplicate
 * invite.
 *
 * <p>Two invites for the same user can both pass the "already a member?"
 * lookup (D15: E=F) before either commits. The database's unique
 * {@code (calendar_id, user_id)} constraint then rejects the second insert.
 * A single-threaded test against the real database cannot reproduce that
 * timing, so the repositories are mocked. The lookup returns empty (the
 * other request's row is not visible yet) and {@code saveAndFlush} throws as
 * the database would.
 *
 * <pre>
 * Test | Decision | Values | Outcome | Shows
 * N15  | D17      | V=T    | 409     | V (N15 against N4 in SharingInviteMcdcTest, V=F)
 * </pre>
 */
class SharingServiceRaceTest {

    @Test
    void n15_d17_concurrentDuplicateIsConflict() {
        CalendarRepository calendars = mock(CalendarRepository.class);
        CalendarMembershipRepository memberships =
                mock(CalendarMembershipRepository.class);
        UserDirectory users = mock(UserDirectory.class);

        CalendarEntity calendar = new CalendarEntity(
                "owner", "Shared calendar", CalendarType.GROUP, "#4285F4");
        when(calendars.findByIdAndDeletedAtIsNull("cal-1"))
                .thenReturn(Optional.of(calendar));
        when(users.findUserIdByEmail("bob@example.com"))
                .thenReturn(Optional.of("bob"));
        // D15: E=F. The racing request's row is not visible yet. (Mockito
        // returns an empty Optional by default; this stub just makes it
        // explicit.)
        when(memberships.findByCalendar_IdAndUserId(any(), any()))
                .thenReturn(Optional.empty());
        // D17: V=T. The unique constraint rejects the insert.
        when(memberships.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException(
                        "uq_calendar_membership_user"));

        SharingService service = new SharingService(calendars, memberships,
                users, new CalendarPermissionService(calendars, memberships));
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.inviteMember("owner", "cal-1",
                        new InviteMemberRequest(
                                "bob@example.com", CalendarRole.VIEWER)));
        assertEquals(409, exception.getStatusCode().value());
    }
}
