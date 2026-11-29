package net.bp4k.locationlens.service;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;

/**
 * The single place that decides what a user may do on a calendar.
 *
 * <h2>Effective role</h2>
 * A user's role on a calendar is {@code OWNER} if they own it, otherwise
 * the role of their {@code ACTIVE}, non-removed membership. Anyone else has
 * no role: pending invitees, removed members, strangers, and anyone asking
 * about a missing or soft-deleted calendar. Roles are ranked OWNER &gt;
 * EDITOR &gt; VIEWER (see {@link CalendarRole#grants}).
 *
 * <h2>Role behaviour</h2>
 * <table>
 *   <caption>Who may do what</caption>
 *   <tr><th>Action</th><th>Viewer</th><th>Editor</th><th>Owner</th><th>Check</th></tr>
 *   <tr><td>View calendar and events</td><td>yes</td><td>yes</td><td>yes</td>
 *       <td>{@link #canViewCalendar}, {@code requireRole(VIEWER)}</td></tr>
 *   <tr><td>Create and edit events</td><td>no</td><td>yes</td><td>yes</td>
 *       <td>{@link #canEditCalendar}, {@code requireRole(EDITOR)}</td></tr>
 *   <tr><td>Edit calendar settings (name, colour)</td><td>no</td>
 *       <td><b>yes</b>*</td><td>yes</td><td>{@code requireRole(EDITOR)}</td></tr>
 *   <tr><td>View the member list</td><td>no</td><td>yes</td><td>yes</td>
 *       <td>{@code requireRole(EDITOR)}</td></tr>
 *   <tr><td>Manage members (invite, change role, remove others)</td><td>no</td>
 *       <td>no</td><td>yes</td><td>{@link #canManageMembers}, {@code requireRole(OWNER)}</td></tr>
 *   <tr><td>Delete calendar</td><td>no</td><td>no</td><td>yes</td>
 *       <td>{@code requireRole(OWNER)}</td></tr>
 * </table>
 * * Deliberate deviation from the 3.5 spec, which makes calendar settings
 * owner-only: editors keep the right they already had (see the README).
 * Members removing themselves is not a role check; see
 * {@code SharingService.removeMember}.
 *
 * <h2>Decisions (MC/DC labels, covered by {@code CalendarPermissionMcdcTest})</h2>
 * <ul>
 *   <li>PD1: R = {@code requiredRole == null} (IllegalArgumentException)</li>
 *   <li>PD2: {@code A || B}, where A = {@code userId == null} and
 *       B = {@code userId.isBlank()} (401 in requireRole, empty in
 *       findRole)</li>
 *   <li>PD3: P = active calendar found (404 in requireRole, empty in
 *       findRole)</li>
 *   <li>PD4: O = the user is the owner (role OWNER without a lookup)</li>
 *   <li>PD5: M = an ACTIVE, non-removed membership is found (no role
 *       otherwise)</li>
 *   <li>PD6: G = the role grants the required role (403 when not)</li>
 *   <li>PD7: {@code RP && G} in {@code hasRole}, where RP = a role is
 *       present</li>
 * </ul>
 * These replace the retired {@code SharingService} labels D3, D4, D5 and
 * D12, whose logic moved here.
 */
@Service
public class CalendarPermissionService {

    private final CalendarRepository calendarRepository;
    private final CalendarMembershipRepository membershipRepository;

    public CalendarPermissionService(
            CalendarRepository calendarRepository,
            CalendarMembershipRepository membershipRepository) {
        this.calendarRepository = calendarRepository;
        this.membershipRepository = membershipRepository;
    }

    /**
     * Whether the user may view the calendar and its events (VIEWER and up).
     * Never throws: a blank user or a missing calendar gives false.
     */
    @Transactional(readOnly = true)
    public boolean canViewCalendar(String userId, String calendarId) {
        return hasRole(userId, calendarId, CalendarRole.VIEWER);
    }

    /**
     * Whether the user may create and edit events (EDITOR and up). Never
     * throws: a blank user or a missing calendar gives false.
     */
    @Transactional(readOnly = true)
    public boolean canEditCalendar(String userId, String calendarId) {
        return hasRole(userId, calendarId, CalendarRole.EDITOR);
    }

    /**
     * Whether the user may manage members: invite, change roles and remove
     * others (OWNER only). Never throws: a blank user or a missing calendar
     * gives false.
     */
    @Transactional(readOnly = true)
    public boolean canManageMembers(String userId, String calendarId) {
        return hasRole(userId, calendarId, CalendarRole.OWNER);
    }

    /**
     * Throws unless the user's effective role is at least
     * {@code requiredRole}.
     *
     * <p>Checks run in this order, matching every endpoint:
     * <ol>
     *   <li>401 when {@code userId} is null or blank</li>
     *   <li>404 when the calendar is missing or soft-deleted</li>
     *   <li>403 when the user has no role, or a lower one</li>
     * </ol>
     *
     * @throws IllegalArgumentException when {@code requiredRole} is null (a
     *         programming error, not a client error)
     * @throws org.springframework.web.server.ResponseStatusException with
     *         the statuses listed above
     */
    @Transactional(readOnly = true)
    public void requireRole(
            String userId, String calendarId, CalendarRole requiredRole) {
        requireNonNullRole(requiredRole); // PD1
        // PD2: A = userId == null, B = userId.isBlank(); 401 when A || B
        if (isBlank(userId)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated user is required");
        }
        // PD3: P = active calendar found; 404 when not P
        CalendarEntity calendar = calendarRepository
                .findByIdAndDeletedAtIsNull(calendarId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Calendar not found"));
        requireRole(userId, calendar, requiredRole);
    }

    /**
     * The user's effective role (see the class description), or empty when
     * they have none. A blank user or a missing calendar gives empty.
     */
    @Transactional(readOnly = true)
    public Optional<CalendarRole> findRole(String userId, String calendarId) {
        // PD2: A || B; empty when true
        if (isBlank(userId)) {
            return Optional.empty();
        }
        // PD3: P = active calendar found; empty when not P
        return calendarRepository.findByIdAndDeletedAtIsNull(calendarId)
                .flatMap(calendar -> findRole(userId, calendar));
    }

    /**
     * {@link #requireRole(String, String, CalendarRole)} for a calendar the
     * caller has already loaded (and checked is active), without reading it
     * again. The caller is responsible for the 401 and 404 checks; this only
     * does the 403.
     *
     * @return the user's effective role, so callers can report it
     */
    CalendarRole requireRole(
            String userId, CalendarEntity calendar, CalendarRole requiredRole) {
        requireNonNullRole(requiredRole); // PD1
        // PD4 and PD5 decide the role; no role gives 403.
        CalendarRole role = findRole(userId, calendar)
                .orElseThrow(() -> forbidden(
                        "You do not have access to this calendar"));
        // PD6: G = role grants requiredRole; 403 when not G
        if (!role.grants(requiredRole)) {
            throw forbidden("This action requires the " + requiredRole
                    + " role or higher");
        }
        return role;
    }

    /** {@link #findRole(String, String)} for an already loaded, active calendar. */
    Optional<CalendarRole> findRole(String userId, CalendarEntity calendar) {
        // PD4: O = user is the owner; OWNER when O.
        // Checked first, so a stray membership row for the owner cannot
        // lower their role.
        if (userId.equals(calendar.getOwnerId())) {
            return Optional.of(CalendarRole.OWNER);
        }
        // PD5: M = ACTIVE, non-removed membership found; no role when not M.
        // Only ACTIVE memberships grant a role. PENDING invitations and
        // removed rows grant nothing.
        return membershipRepository
                .findByCalendar_IdAndUserIdAndStatusAndDeletedAtIsNull(
                        calendar.getId(), userId, MembershipStatus.ACTIVE)
                .map(CalendarMembershipEntity::getRole);
    }

    private boolean hasRole(
            String userId, String calendarId, CalendarRole requiredRole) {
        // PD7: RP = role present, G = role grants requiredRole; true when
        // RP && G
        return findRole(userId, calendarId)
                .map(role -> role.grants(requiredRole))
                .orElse(false);
    }

    private static void requireNonNullRole(CalendarRole requiredRole) {
        // PD1: R = requiredRole == null; IllegalArgumentException when R
        if (requiredRole == null) {
            throw new IllegalArgumentException("requiredRole must not be null");
        }
    }

    private static boolean isBlank(String userId) {
        return userId == null || userId.isBlank();
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }
}
