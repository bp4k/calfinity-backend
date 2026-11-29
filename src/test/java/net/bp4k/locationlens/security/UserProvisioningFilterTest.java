package net.bp4k.locationlens.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication
        .JwtAuthenticationToken;

import jakarta.servlet.FilterChain;

import net.bp4k.locationlens.service.UserDirectory;

/**
 * White-box MC/DC tests for {@link UserProvisioningFilter}. Labels (F1 to
 * F3) match the {@code // Fn} comments in the filter. The security context is
 * set directly and the {@link UserDirectory} is mocked, so each test can
 * check exactly what was recorded. Every test also checks that the request
 * continues down the chain, because provisioning must never block a request.
 *
 * <pre>
 * Test | Decision | Values   | Outcome                         | Shows
 * -----+----------+----------+---------------------------------+----------
 * P1   | F1       | J=F      | not recorded; chain continues   | J (P1/P4)
 * P2   | F2       | A=T B=-  | not recorded; chain continues   | A (P2/P4)
 * P3   | F2       | A=F B=T  | not recorded; chain continues   | B (P3/P4)
 * P4   | F1-F3    | J=T, A=F, B=F, V=F | recorded; chain continues | baseline
 * P5   | F3       | V=T      | exception swallowed; continues  | V (P5/P4)
 * </pre>
 */
class UserProvisioningFilterTest {

    private UserDirectory userDirectory;
    private UserProvisioningFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        userDirectory = mock(UserDirectory.class);
        filter = new UserProvisioningFilter(userDirectory);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        chain = mock(FilterChain.class);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static void authenticateAs(Jwt jwt) {
        SecurityContextHolder.getContext()
                .setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token").header("alg", "none")
                .claim("scope", "openid");
    }

    private void runFilterAndExpectChainContinues() throws Exception {
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(request, response);
    }

    /** P1. F1: J=F (no authentication at all), so nothing is recorded. */
    @Test
    void p1_f1_noJwtAuthentication() throws Exception {
        runFilterAndExpectChainContinues();
        verify(userDirectory, never()).recordUser(any(), any());
    }

    /** P2. F2: A=T (no subject claim), B not evaluated, so skipped. */
    @Test
    void p2_f2_nullSubject() throws Exception {
        authenticateAs(token().build());
        runFilterAndExpectChainContinues();
        verify(userDirectory, never()).recordUser(any(), any());
    }

    /** P3. F2: A=F, B=T (whitespace-only subject), so skipped. */
    @Test
    void p3_f2_blankSubject() throws Exception {
        authenticateAs(token().subject("  ").build());
        runFilterAndExpectChainContinues();
        verify(userDirectory, never()).recordUser(any(), any());
    }

    /** P4. Baseline: J=T, A=F, B=F, V=F, so the subject and email are recorded. */
    @Test
    void p4_baseline_recordsUser() throws Exception {
        authenticateAs(token().subject("bob")
                .claim("email", "bob@example.com").build());
        runFilterAndExpectChainContinues();
        verify(userDirectory).recordUser("bob", "bob@example.com");
    }

    /**
     * P5. F3: V=T (a racing first request already inserted the row). The
     * exception is swallowed and the caller's request still proceeds.
     */
    @Test
    void p5_f3_recordRaceIsSwallowed() throws Exception {
        authenticateAs(token().subject("bob")
                .claim("email", "bob@example.com").build());
        doThrow(new DataIntegrityViolationException("users_pkey"))
                .when(userDirectory).recordUser("bob", "bob@example.com");
        runFilterAndExpectChainContinues();
    }
}
