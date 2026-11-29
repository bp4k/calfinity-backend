package net.bp4k.locationlens.dto;

/** Current user profile. The ID is the stable Keycloak subject. */
public record UserResponse(String id, String email, String displayName) {
}
