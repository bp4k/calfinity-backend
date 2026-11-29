package net.bp4k.locationlens.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.MembershipResponse;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;

/**
 * Calendar sharing: who has access to a calendar and in what role.
 *
 * <h2>Membership model</h2>
 * <ul>
 *   <li>The owner is stored on {@link CalendarEntity#getOwnerId()}, not as a
 *       membership row, and is always reported as {@code OWNER}.</li>
 *   <li>Other users have a {@link CalendarMembershipEntity} with role
 *       {@code EDITOR} or {@code VIEWER} and status {@code PENDING} (invited,
 *       not yet accepted) or {@code ACTIVE}.</li>
 *   <li>A removed member's row is soft-deleted ({@code deletedAt} set) and is
 *       ignored everywhere.</li>
 * </ul>
 *
 * <h2>Planned operations</h2>
 * Only {@link #getMembers} exists so far. Invite, accept, change-role and
 * remove operations are expected to be added here. They should reuse
 * {@link #requireUserId}, {@link #findActiveCalendar} and the
 * {@code ResponseStatusException} helpers, so that the 401/404/403 order
 * stays the same across the sharing API.
 *
 * <h2>Decisions (MC/DC labels)</h2>
 * Each decision below is marked in the code with a {@code // Dn} comment.
 * {@code SharingServiceMcdcTest} covers each one with MC/DC.
 * <ul>
 *   <li>D1: {@code A || B}, where A = {@code userId == null} and
 *       B = {@code userId.isBlank()}</li>
 *   <li>D2: P = calendar found (active)</li>
 *   <li>D3: O = caller is the owner</li>
 *   <li>D4: M = caller's non-removed membership found</li>
 *   <li>D5: {@code C || E}, where C = {@code status != ACTIVE} and
 *       E = {@code role != EDITOR}</li>
 *   <li>D6: L = another membership row remains in the loop</li>
 *   <li>D7: S = the membership row belongs to the owner</li>
 * </ul>
 */
@Service
public class SharingService {

    private final CalendarRepository calendarRepository;
    private final CalendarMembershipRepository membershipRepository;

    public SharingService(
            CalendarRepository calendarRepository,
            CalendarMembershipRepository membershipRepository) {
        this.calendarRepository = calendarRepository;
        this.membershipRepository = membershipRepository;
    }

    /**
     * Lists everyone who has, or has been invited to, access to a calendar.
     *
     * <p>The owner comes first, followed by non-removed memberships (both
     * {@code ACTIVE} and {@code PENDING}) in creation order. A stray
     * membership row for the owner is skipped, so the owner appears once.
     *
     * <p>Allowed callers are the owner and an {@code ACTIVE} {@code EDITOR}.
     * Checks run in this order:
     * <ol>
     *   <li>401 when {@code userId} is null or blank</li>
     *   <li>404 when the calendar is missing or soft-deleted</li>
     *   <li>403 when the caller is a {@code VIEWER}, has a {@code PENDING}
     *       invitation, was removed, or is not a member</li>
     * </ol>
     *
     * @param userId     the authenticated caller's subject
     * @param calendarId the calendar to list
     * @return the owner followed by members, never empty
     * @throws ResponseStatusException with the statuses listed above
     */
    @Transactional(readOnly = true)
    public List<MembershipResponse> getMembers(
            String userId, String calendarId) {
        requireUserId(userId);
        CalendarEntity calendar = findActiveCalendar(calendarId);
        requireCanViewMembers(calendar, userId);

        List<MembershipResponse> members = new ArrayList<>();
        members.add(ownerEntry(calendar));
        // D6: L = another membership row remains
        for (CalendarMembershipEntity membership : membershipRepository
                .findAllByCalendar_IdAndDeletedAtIsNullOrderByCreatedAtAsc(
                        calendar.getId())) {
            // D7: S = row belongs to the owner (stray row, skip it)
            if (calendar.getOwnerId().equals(membership.getUserId())) {
                continue;
            }
            members.add(toResponse(membership));
        }
        return members;
    }

    /**
     * Allows the owner or an {@code ACTIVE} {@code EDITOR}; otherwise 403.
     * Removed memberships are not found by the query, so they also get 403.
     */
    private void requireCanViewMembers(
            CalendarEntity calendar, String userId) {
        // D3: O = caller is the owner
        if (userId.equals(calendar.getOwnerId())) {
            return;
        }
        // D4: M = non-removed membership found; 403 when absent
        CalendarMembershipEntity membership = membershipRepository
                .findByCalendar_IdAndUserIdAndDeletedAtIsNull(
                        calendar.getId(), userId)
                .orElseThrow(() -> forbidden(
                        "You do not have access to this calendar"));
        // D5: C = status != ACTIVE, E = role != EDITOR; 403 when C || E
        if (membership.getStatus() != MembershipStatus.ACTIVE
                || membership.getRole() != CalendarRole.EDITOR) {
            throw forbidden("Only owners and editors can view members");
        }
    }

    private CalendarEntity findActiveCalendar(String calendarId) {
        // D2: P = active calendar found; 404 when absent
        return calendarRepository.findByIdAndDeletedAtIsNull(calendarId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Calendar not found"));
    }

    private static MembershipResponse ownerEntry(CalendarEntity calendar) {
        return new MembershipResponse(
                calendar.getOwnerId(),
                CalendarRole.OWNER,
                MembershipStatus.ACTIVE,
                calendar.getCreatedAt());
    }

    private static MembershipResponse toResponse(
            CalendarMembershipEntity membership) {
        return new MembershipResponse(
                membership.getUserId(),
                membership.getRole(),
                membership.getStatus(),
                membership.getCreatedAt());
    }

    private static void requireUserId(String userId) {
        // D1: A = userId == null, B = userId.isBlank(); 401 when A || B
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated user is required");
        }
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }
}
