package net.bp4k.locationlens.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.InviteMemberRequest;
import net.bp4k.locationlens.dto.InvitationResponse;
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
 * <h2>Membership operations</h2>
 * {@link #getMembers}, {@link #inviteMember}, {@link #changeMemberRole} and
 * {@link #removeMember} manage membership. Invitation listing and acceptance
 * reuse
 * {@link #requireUserId}, {@link #findActiveCalendar} and the
 * {@code ResponseStatusException} helpers, so that the 401/404/403 order
 * stays the same across the sharing API.
 *
 * <h2>Decisions (MC/DC labels)</h2>
 * Each decision below is marked in the code with a {@code // Dn} comment.
 * {@code SharingServiceMcdcTest} covers D1, D2, D6 and D7
 * ({@code getMembers}).
 * {@code SharingInviteMcdcTest} and {@code SharingServiceRaceTest} cover
 * D8 to D17 ({@code inviteMember}, which also reuses D1 and D2).
 * {@code SharingChangeRoleMcdcTest} covers D18 and D19
 * ({@code changeMemberRole}, which also reuses D1, D2 and D11).
 * {@code SharingRemoveMcdcTest} covers D20 to D22 ({@code removeMember},
 * which also reuses D1 and D2).
 * <ul>
 *   <li>D1: {@code A || B}, where A = {@code userId == null} and
 *       B = {@code userId.isBlank()}</li>
 *   <li>D2: P = calendar found (active)</li>
 *   <li>D3, D4, D5: <i>retired</i>. The member-list access check moved to
 *       {@code CalendarPermissionService.requireRole(EDITOR)}: D3 is now
 *       PD4, D4 is PD5, and D5's status condition is the ACTIVE filter in
 *       PD5, with its role condition in PD6.</li>
 *   <li>D6: L = another membership row remains in the loop</li>
 *   <li>D7: S = the membership row belongs to the owner</li>
 *   <li>D8: Q = {@code request == null}</li>
 *   <li>D9: {@code A || B}, where A = {@code email == null} and
 *       B = {@code email.isBlank()}</li>
 *   <li>D10: {@code L || R}, where L = {@code length > 254} and
 *       R = {@code !EMAIL.matches}</li>
 *   <li>D11: {@code N || O}, where N = {@code role == null} and
 *       O = {@code role == OWNER}</li>
 *   <li>D12: <i>retired</i>. The owner-only check moved to
 *       {@code CalendarPermissionService.requireRole(OWNER)} (PD4 to PD6).</li>
 *   <li>D13: U = invitee's email is known</li>
 *   <li>D14: S = invitee is the owner (self-invite)</li>
 *   <li>D15: E = a membership row exists (removed rows included)</li>
 *   <li>D16: X = that row is not removed ({@code deletedAt == null})</li>
 *   <li>D17: V = {@code saveAndFlush} throws
 *       {@code DataIntegrityViolationException} (concurrent duplicate)</li>
 *   <li>D18: T = {@code calendar.getOwnerId().equals(memberId)} (the
 *       role-change target is the owner)</li>
 *   <li>D19: M = target's non-removed membership found</li>
 *   <li>D20: {@code NO && NS}, where NO = caller is not the owner and
 *       NS = caller is not the member being removed (403 when true)</li>
 *   <li>D21: T = the member being removed is the owner (409)</li>
 *   <li>D22: M = their non-removed membership found (404 when not)</li>
 * </ul>
 */
@Service
public class SharingService {

    private static final int MAX_EMAIL_LENGTH = 254;
    // Deliberately loose: one "@" with something on each side and no
    // spaces. Whether the address is real is decided by the user lookup.
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+");

    private final CalendarRepository calendarRepository;
    private final CalendarMembershipRepository membershipRepository;
    private final UserDirectory userDirectory;
    private final CalendarPermissionService permissions;

    public SharingService(
            CalendarRepository calendarRepository,
            CalendarMembershipRepository membershipRepository,
            UserDirectory userDirectory,
            CalendarPermissionService permissions) {
        this.calendarRepository = calendarRepository;
        this.membershipRepository = membershipRepository;
        this.userDirectory = userDirectory;
        this.permissions = permissions;
    }

    /**
     * Invites a user, by email, to a calendar as a {@code PENDING} member.
     *
     * <p>Only the owner may invite. The email is trimmed and matched
     * case-insensitively against users known to the {@link UserDirectory}
     * (anyone who has made an authenticated API request). A previously
     * removed member is re-invited by reusing their membership row: it is
     * set back to {@code PENDING} with the new role. Its original
     * {@code createdAt} (shown as {@code joinedAt}) is kept.
     *
     * <p>Checks run in this order:
     * <ol>
     *   <li>401 when {@code ownerId} is null or blank</li>
     *   <li>400 when the request is missing; the email is missing, blank,
     *       malformed or longer than 254 characters; or the role is missing
     *       or {@code OWNER}</li>
     *   <li>404 when the calendar is missing or soft-deleted</li>
     *   <li>403 when the caller is not the owner</li>
     *   <li>404 when no known user has the email</li>
     *   <li>400 when the email belongs to the owner (self-invite)</li>
     *   <li>409 when the user already has a {@code PENDING} or
     *       {@code ACTIVE} membership, including a concurrent duplicate
     *       caught by the database</li>
     * </ol>
     *
     * @param ownerId    the authenticated caller's subject
     * @param calendarId the calendar to share
     * @param request    the invitee's email and role
     * @return the new membership, with status {@code PENDING}
     * @throws ResponseStatusException with the statuses listed above
     */
    @Transactional
    public MembershipResponse inviteMember(
            String ownerId, String calendarId, InviteMemberRequest request) {
        requireUserId(ownerId); // D1
        // D8: Q = request == null; 400 when Q
        if (request == null) {
            throw badRequest("Invite request is required");
        }
        String email = validateEmail(request.email());
        CalendarRole role = requireInvitableRole(request.role());

        CalendarEntity calendar = findActiveCalendar(calendarId); // D2
        // Manage members: OWNER only.
        permissions.requireRole(ownerId, calendar, CalendarRole.OWNER);

        // D13: U = email is known; 404 when not U.
        // Resolved only after the owner check, so non-owners cannot use
        // this endpoint to probe which emails are registered.
        String inviteeId = userDirectory.findUserIdByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "No user has that email"));
        // D14: S = invitee is the owner; 400 when S.
        // Compared by ID, so letter case in the email does not matter.
        if (inviteeId.equals(calendar.getOwnerId())) {
            throw badRequest("You cannot invite yourself");
        }

        // Includes removed rows: the unique (calendar_id, user_id)
        // constraint means a removed member's row must be reused.
        Optional<CalendarMembershipEntity> existing = membershipRepository
                .findByCalendar_IdAndUserId(calendar.getId(), inviteeId);
        CalendarMembershipEntity membership;
        // D15: E = a membership row exists (removed rows included)
        if (existing.isPresent()) {
            membership = existing.get();
            // D16: X = row is not removed; 409 when X, else reuse the row
            if (membership.getDeletedAt() == null) {
                throw conflict("User is already a member or has been invited");
            }
            // Re-invite a removed member. createdAt (joinedAt) is kept.
            membership.setDeletedAt(null);
            membership.setRole(role);
            membership.setStatus(MembershipStatus.PENDING);
        } else {
            membership = new CalendarMembershipEntity(
                    calendar, inviteeId, role, MembershipStatus.PENDING);
        }

        // D17: V = saveAndFlush throws DataIntegrityViolationException; 409
        // when V.
        try {
            // saveAndFlush so a concurrent duplicate caught only by the
            // unique constraint still surfaces as 409 here.
            membership = membershipRepository.saveAndFlush(membership);
        } catch (DataIntegrityViolationException exception) {
            throw conflict("User is already a member or has been invited");
        }
        return toResponse(membership);
    }

    /**
     * Changes the role of a calendar member or pending invitee.
     *
     * <p>Only the owner may change roles. A {@code PENDING} invitation can
     * have its role changed and stays {@code PENDING}. Setting the role a
     * member already has succeeds and changes nothing. The owner's own role
     * can never be changed: there is exactly one owner, stored on the
     * calendar, so any change would demote the final owner. Ownership
     * transfer ({@code OWNER} as the new role) is not supported.
     *
     * <p>Checks run in this order:
     * <ol>
     *   <li>401 when {@code ownerId} is null or blank</li>
     *   <li>400 when {@code role} is null or {@code OWNER}</li>
     *   <li>404 when the calendar is missing or soft-deleted</li>
     *   <li>403 when the caller is not the owner</li>
     *   <li>409 when {@code memberId} is the owner (demoting the final
     *       owner)</li>
     *   <li>404 when {@code memberId} has no membership, or it was
     *       removed</li>
     * </ol>
     *
     * @param ownerId    the authenticated caller's subject
     * @param calendarId the calendar
     * @param memberId   the member's user ID (as in {@code MembershipResponse.userId})
     * @param role       the new role
     * @return the updated membership; its status is unchanged
     * @throws ResponseStatusException with the statuses listed above
     */
    @Transactional
    public MembershipResponse changeMemberRole(
            String ownerId, String calendarId, String memberId,
            CalendarRole role) {
        requireUserId(ownerId); // D1
        // Same rule as invites: EDITOR or VIEWER only (no ownership transfer).
        CalendarRole newRole = requireInvitableRole(role); // D11
        CalendarEntity calendar = findActiveCalendar(calendarId); // D2
        // Manage members: OWNER only.
        permissions.requireRole(ownerId, calendar, CalendarRole.OWNER);

        // The owner is the only owner and has no membership row, so changing
        // their role would leave the calendar without an owner. This check
        // runs before the lookup, so a stray membership row for the owner is
        // never touched.
        // D18: T = target is the owner; 409 when T
        if (calendar.getOwnerId().equals(memberId)) {
            throw conflict("The calendar owner's role cannot be changed");
        }

        // D19: M = non-removed membership found; 404 when not M.
        // Status-blind lookup: PENDING invitations can be changed too.
        // Removed rows are excluded, so a removed member gets 404.
        CalendarMembershipEntity membership = membershipRepository
                .findByCalendar_IdAndUserIdAndDeletedAtIsNull(
                        calendar.getId(), memberId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Member not found"));
        membership.setRole(newRole); // Status is left as it is.
        return toResponse(membershipRepository.save(membership));
    }

    /**
     * Removes a member from a calendar, or lets a member leave it.
     *
     * <p>The owner may remove any member, which also revokes a
     * {@code PENDING} invitation. An editor or viewer may remove only
     * themselves: leaving the calendar, or declining a pending invitation.
     * The owner can never be removed, because the calendar has exactly one
     * owner.
     *
     * <p>Removal is a soft delete ({@code deletedAt} is set). The row is kept,
     * so a later invite reuses it, and every access check ignores it from
     * then on.
     *
     * <p>Checks run in this order:
     * <ol>
     *   <li>401 when {@code callerId} is null or blank</li>
     *   <li>404 when the calendar is missing or soft-deleted</li>
     *   <li>403 when the caller is neither the owner nor {@code memberId}</li>
     *   <li>409 when {@code memberId} is the owner (removing the final owner,
     *       including the owner removing themselves)</li>
     *   <li>404 when {@code memberId} has no membership, or it was already
     *       removed</li>
     * </ol>
     *
     * @param callerId   the authenticated caller's subject: the owner, or the
     *                   member removing themselves. The spec calls this
     *                   {@code ownerId}; it was renamed because members may
     *                   also call it.
     * @param calendarId the calendar
     * @param memberId   the user ID of the member to remove
     * @throws ResponseStatusException with the statuses listed above
     */
    @Transactional
    public void removeMember(
            String callerId, String calendarId, String memberId) {
        requireUserId(callerId); // D1
        CalendarEntity calendar = findActiveCalendar(calendarId); // D2
        requireOwnerOrSelf(calendar, callerId, memberId); // D20

        // D21: T = target is the owner; 409 when T.
        // The owner has no membership row and is the only owner. Removing
        // them would leave the calendar ownerless. This check runs before the
        // lookup, so a stray membership row for the owner is never touched.
        if (calendar.getOwnerId().equals(memberId)) {
            throw conflict("The calendar owner cannot be removed");
        }

        // D22: M = non-removed membership found; 404 when not M.
        // Status-blind lookup: PENDING invitations can be revoked or
        // declined too. Already removed rows are excluded, so removing twice
        // gets 404.
        CalendarMembershipEntity membership = membershipRepository
                .findByCalendar_IdAndUserIdAndDeletedAtIsNull(
                        calendar.getId(), memberId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Member not found"));
        // Soft delete: the row is kept so a later invite can reuse it.
        membership.setDeletedAt(Instant.now());
        membershipRepository.save(membership);
    }

    /**
     * 403 unless the caller is the owner (who may remove anyone) or is
     * removing themselves (leaving or declining).
     */
    private static void requireOwnerOrSelf(
            CalendarEntity calendar, String callerId, String memberId) {
        // D20: NO = caller is not the owner, NS = caller is not the member
        // being removed; 403 when NO && NS
        if (!callerId.equals(calendar.getOwnerId())
                && !callerId.equals(memberId)) {
            throw forbidden(
                    "Only the calendar owner can remove other members");
        }
    }

    /** 400 unless the email is present, at most 254 characters and has the shape a@b. */
    private static String validateEmail(String email) {
        // D9: A = email == null, B = email.isBlank(); 400 when A || B
        if (email == null || email.isBlank()) {
            throw badRequest("Email is required");
        }
        String trimmed = email.strip();
        // D10: L = length > 254, R = !EMAIL.matches; 400 when L || R
        if (trimmed.length() > MAX_EMAIL_LENGTH
                || !EMAIL.matcher(trimmed).matches()) {
            throw badRequest("Email must be a valid address");
        }
        return trimmed;
    }

    /** 400 unless the role is EDITOR or VIEWER. */
    private static CalendarRole requireInvitableRole(CalendarRole role) {
        // D11: N = role == null, O = role == OWNER; 400 when N || O
        if (role == null || role == CalendarRole.OWNER) {
            throw badRequest("Role must be EDITOR or VIEWER");
        }
        return role;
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
        // View the member list: EDITOR and up (owner or ACTIVE editor).
        permissions.requireRole(userId, calendar, CalendarRole.EDITOR);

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

    /** Only pending, non-removed invitations to active calendars for this user. */
    @Transactional(readOnly = true)
    public List<InvitationResponse> getInvitations(String userId) {
        requireUserId(userId);
        return membershipRepository
                .findAllByUserIdAndStatusAndDeletedAtIsNullOrderByCreatedAtAsc(userId, MembershipStatus.PENDING)
                .stream().filter(member -> member.getCalendar().getDeletedAt() == null)
                .map(member -> new InvitationResponse(member.getCalendar().getId(),
                        member.getCalendar().getName(), member.getRole(), member.getCreatedAt()))
                .toList();
    }

    /** Accept only the caller's invitation; repeated acceptance of an active membership is safe. */
    @Transactional
    public MembershipResponse acceptInvitation(String userId, String calendarId) {
        requireUserId(userId);
        findActiveCalendar(calendarId);
        membershipRepository.acceptPendingInvitation(calendarId, userId);
        CalendarMembershipEntity member = membershipRepository
                .findByCalendar_IdAndUserIdAndDeletedAtIsNull(calendarId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation not found"));
        if (member.getStatus() != MembershipStatus.ACTIVE || member.getCalendar().getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitation is no longer available");
        }
        return toResponse(member);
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

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
