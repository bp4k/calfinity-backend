package net.bp4k.locationlens.service;

import java.util.Optional;

/**
 * Maps between users' emails and their user IDs (Keycloak subjects).
 *
 * <p>This is an interface so the lookup source can change without touching
 * the sharing code. The current implementation, {@link DatabaseUserDirectory},
 * only knows users who have made at least one authenticated API request.
 * A Keycloak admin API implementation could replace it later.
 */
public interface UserDirectory {

    /**
     * Finds the user with this email, ignoring case and surrounding spaces.
     *
     * @param email email to look up; must not be null
     * @return the user's ID, or empty when no known user has this email
     */
    Optional<String> findUserIdByEmail(String email);

    /**
     * Records that {@code userId} exists with {@code email}, creating or
     * updating the entry. A null or blank email clears the stored email. If
     * another user currently holds this email, the newer login keeps it.
     *
     * @param userId the Keycloak subject; must not be blank
     * @param email  the token's email claim; may be null
     */
    void recordUser(String userId, String email);
}
