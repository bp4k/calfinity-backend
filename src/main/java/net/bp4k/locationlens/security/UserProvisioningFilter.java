package net.bp4k.locationlens.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication
        .JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import net.bp4k.locationlens.service.UserDirectory;

/**
 * Records the caller in the {@link UserDirectory} on every authenticated
 * request to the bearer-token API, so they can later be invited by email.
 *
 * <p>Registered in {@code SecurityConfig} after
 * {@code BearerTokenAuthenticationFilter}, so the JWT is already verified.
 * Requests without a JWT authentication are passed through untouched.
 *
 * <p>Deliberately <b>not</b> a {@code @Component}: Spring Boot registers every
 * {@code Filter} bean as a servlet filter for all URLs, which would run it
 * outside the security chain as well.
 *
 * <p>Decisions (MC/DC labels, covered by {@code UserProvisioningFilterTest}):
 * <ul>
 *   <li>F1: J = authentication is a {@code JwtAuthenticationToken}</li>
 *   <li>F2: {@code A || B}, where A = {@code subject == null} and
 *       B = {@code subject.isBlank()}</li>
 *   <li>F3: V = {@code recordUser} throws
 *       {@code DataIntegrityViolationException}</li>
 * </ul>
 */
public class UserProvisioningFilter extends OncePerRequestFilter {

    private final UserDirectory userDirectory;

    public UserProvisioningFilter(UserDirectory userDirectory) {
        this.userDirectory = userDirectory;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();
        // F1: J = JWT authentication; record the user only when J
        if (authentication instanceof JwtAuthenticationToken token) {
            record(token.getToken());
        }
        filterChain.doFilter(request, response);
    }

    private void record(Jwt jwt) {
        String subject = jwt.getSubject();
        // F2: A = subject == null, B = subject.isBlank(); skip when A || B
        if (subject == null || subject.isBlank()) {
            return; // The endpoint itself rejects a subject-less token.
        }
        // F3: V = recordUser throws DataIntegrityViolationException;
        // swallowed when V
        try {
            userDirectory.recordUser(subject, jwt.getClaimAsString("email"));
        } catch (DataIntegrityViolationException exception) {
            // Two first requests for the same user raced to insert the row.
            // The other one won, so the user is recorded. Provisioning is
            // best-effort and must not fail the caller's actual request.
        }
    }
}
