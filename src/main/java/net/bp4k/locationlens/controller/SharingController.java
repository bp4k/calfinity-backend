package net.bp4k.locationlens.controller;

import java.util.List;
import java.util.HashMap;

import net.bp4k.locationlens.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import net.bp4k.locationlens.dto.ChangeMemberRoleRequest;
import net.bp4k.locationlens.dto.InviteMemberRequest;
import net.bp4k.locationlens.dto.MembershipResponse;
import net.bp4k.locationlens.service.SharingService;

/**
 * Sharing endpoints for a single calendar, under
 * {@code /api/v1/calendars/{calendarId}}.
 *
 * <p>The {@code /api/v1} prefix is required: {@code SecurityConfig} applies
 * bearer-token authentication only to {@code /api/v1/**}, so a path outside
 * it would fall through to the session-based login chain.
 *
 * <p>The caller is always the JWT {@code sub} claim. Clients cannot act as
 * another user. Authorization and validation live in {@link SharingService};
 * this class only maps HTTP to service calls.
 *
 * <p>Invitation inbox and acceptance are exposed by {@link InvitationController}.
 */
@RestController
@RequestMapping("/api/v1/calendars/{calendarId}")
public class SharingController {

    private final SharingService sharingService;
    private final UserRepository users;

    public SharingController(SharingService sharingService, UserRepository users) {
        this.users = users;
        this.sharingService = sharingService;
    }

    /**
     * {@code GET /api/v1/calendars/{calendarId}/members}: lists the owner
     * followed by active and pending members. See
     * {@link SharingService#getMembers} for ordering and access rules.
     *
     * @return 200 with the member list; 401 without a valid token; 404 for
     *         a missing or deleted calendar; 403 unless the caller is the
     *         owner or an active editor
     */
    @GetMapping("/members")
    public List<MembershipResponse> getMembers(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId) {
        var members = sharingService.getMembers(jwt.getSubject(), calendarId);
        var emails = new HashMap<String, String>();
        users.findAllById(members.stream().map(MembershipResponse::userId).toList())
                .forEach(user -> emails.put(user.getId(), user.getEmail()));
        return members.stream().map(member -> new MembershipResponse(member.userId(), member.role(),
                member.status(), member.joinedAt(), emails.get(member.userId()))).toList();
    }

    /**
     * {@code POST /api/v1/calendars/{calendarId}/members}: invites a user by
     * email. Only the owner may invite. See {@link SharingService#inviteMember}
     * for the rules.
     *
     * <p>No {@code Location} header is sent yet, because there is no
     * {@code GET /members/{userId}} endpoint to point to.
     *
     * @return 201 with the {@code PENDING} membership; 400 for an invalid
     *         body (including an unknown role name or a self-invite); 401
     *         without a valid token; 403 unless the caller is the owner;
     *         404 for a missing calendar or unknown email; 409 when the user
     *         is already a pending or active member
     */
    @PostMapping("/members")
    public ResponseEntity<MembershipResponse> inviteMember(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId,
            @RequestBody InviteMemberRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                sharingService.inviteMember(
                        jwt.getSubject(), calendarId, request));
    }

    /**
     * {@code PUT /api/v1/calendars/{calendarId}/members/{memberId}}: changes a
     * member's role. {@code memberId} is the member's user ID. Only the owner
     * may do this. See {@link SharingService#changeMemberRole} for the rules.
     *
     * @return 200 with the updated membership; 400 for a missing or
     *         malformed body, or a role that is missing, unknown or
     *         {@code OWNER}; 401 without a valid token; 403 unless the caller
     *         is the owner; 404 for a missing calendar or a missing or
     *         removed member; 409 when the target is the owner
     */
    @PutMapping("/members/{memberId}")
    public MembershipResponse changeMemberRole(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId,
            @PathVariable String memberId,
            @RequestBody ChangeMemberRoleRequest request) {
        return sharingService.changeMemberRole(
                jwt.getSubject(), calendarId, memberId, request.role());
    }

    /**
     * {@code DELETE /api/v1/calendars/{calendarId}/members/{memberId}}:
     * removes a member. {@code memberId} is the member's user ID. The owner
     * may remove anyone except themselves; an editor or viewer may remove
     * only themselves (leave, or decline an invitation). See
     * {@link SharingService#removeMember} for the rules.
     *
     * @return 204 on success; 401 without a valid token; 403 when the caller
     *         is neither the owner nor the member; 404 for a missing calendar
     *         or a missing or already removed member; 409 when the target is
     *         the owner
     */
    @DeleteMapping("/members/{memberId}")
    public ResponseEntity<Void> removeMember(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId,
            @PathVariable String memberId) {
        sharingService.removeMember(jwt.getSubject(), calendarId, memberId);
        return ResponseEntity.noContent().build();
    }
    /** Leave or decline using the authenticated identity, including for viewers and pending invitees. */
    @DeleteMapping("/members/me")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId) {
        sharingService.removeMember(jwt.getSubject(), calendarId, jwt.getSubject());
        return ResponseEntity.noContent().build();
    }

}
