package net.bp4k.locationlens.controller;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import net.bp4k.locationlens.dto.UserResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {

    /**
     * Resolves a profile from the validated token, including on first login.
     * Calendar ownership uses the same Keycloak subject as the user ID.
     */
    @GetMapping("/api/users/me")
    public ResponseEntity<?> currentUser(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            return ResponseEntity.status(401).body(Map.of(
                    "code", "INVALID_TOKEN",
                    "message", "A token with a user subject is required."));
        }
        return ResponseEntity.ok(new UserResponse(
                jwt.getSubject(), jwt.getClaimAsString("email"), displayName(jwt)));
    }

    private String displayName(Jwt jwt) {
        String fullName = Stream.of(jwt.getClaimAsString("given_name"),
                        jwt.getClaimAsString("family_name"))
                .filter(value -> value != null && !value.isBlank())
                .map(String::strip)
                .collect(Collectors.joining(" "));
        return Stream.of(jwt.getClaimAsString("name"), fullName,
                        jwt.getClaimAsString("preferred_username"), jwt.getSubject())
                .filter(value -> value != null && !value.isBlank())
                .map(String::strip)
                .findFirst().orElseThrow();
    }
}
