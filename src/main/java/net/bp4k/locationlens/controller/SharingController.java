package net.bp4k.locationlens.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
 * <p>Planned endpoints (not implemented yet), which should be added here:
 * <ul>
 *   <li>{@code POST /members}: invite a user (creates a {@code PENDING}
 *       membership)</li>
 *   <li>accepting an invitation ({@code PENDING} becomes {@code ACTIVE})</li>
 *   <li>{@code PUT /members/{userId}}: change a member's role</li>
 *   <li>{@code DELETE /members/{userId}}: remove a member (soft delete)</li>
 * </ul>
 * When they land, the test helpers in {@code SharingFixtures} should be
 * switched to call them.
 */
@RestController
@RequestMapping("/api/v1/calendars/{calendarId}")
public class SharingController {

    private final SharingService sharingService;

    public SharingController(SharingService sharingService) {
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
        return sharingService.getMembers(jwt.getSubject(), calendarId);
    }
}
