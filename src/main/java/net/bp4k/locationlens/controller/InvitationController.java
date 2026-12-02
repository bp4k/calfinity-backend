package net.bp4k.locationlens.controller;

import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import net.bp4k.locationlens.dto.InvitationResponse;
import net.bp4k.locationlens.dto.MembershipResponse;
import net.bp4k.locationlens.service.SharingService;

@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationController {
    private final SharingService sharing;

    public InvitationController(SharingService sharing) { this.sharing = sharing; }

    @GetMapping
    public List<InvitationResponse> getInvitations(@AuthenticationPrincipal Jwt jwt) {
        return sharing.getInvitations(jwt.getSubject());
    }

    @PostMapping("/{calendarId}/accept")
    public MembershipResponse acceptInvitation(@AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId) {
        return sharing.acceptInvitation(jwt.getSubject(), calendarId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> statusError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of(
                "code", "INVITATION_NOT_AVAILABLE", "message", error.getReason()));
    }
}
