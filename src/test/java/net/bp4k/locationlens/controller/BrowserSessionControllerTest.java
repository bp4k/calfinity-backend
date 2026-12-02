package net.bp4k.locationlens.controller;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import net.bp4k.locationlens.dto.TokenResponse;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the actual OAuth refresh and revocation HTTP requests without live IDP credentials. */
class BrowserSessionControllerTest {
    HttpServer provider;
    String base;
    AtomicReference<String> form = new AtomicReference<>();
    AtomicReference<String> authorization = new AtomicReference<>();
    String response = "{\"access_token\":\"new-access\",\"token_type\":\"Bearer\",\"expires_in\":300,\"refresh_token\":\"rotated-refresh\"}";
    int status = 200;
    @BeforeEach void startProvider() throws Exception {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/", exchange -> {
            form.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        provider.start();
        base = "http://127.0.0.1:" + provider.getAddress().getPort();
    }
    @AfterEach void stopProvider() { provider.stop(0); }
    BrowserSessionController controller(ClientAuthenticationMethod method, boolean revocation) {
        var registration = ClientRegistration.withRegistrationId("common-idp")
                .clientId("browser-client").clientSecret("server-secret").clientAuthenticationMethod(method)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/callback").authorizationUri(base + "/authorize")
                .tokenUri(base + "/token").providerConfigurationMetadata(revocation ? Map.of("revocation_endpoint", base + "/revoke") : Map.of()).build();
        return new BrowserSessionController(id -> registration);
    }
    @Test void refreshRotatesCredentialsAndAuthenticatesTheServerClient() {
        var result = controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true)
                .refresh(new BrowserSessionController.Request("old-refresh"));
        assertEquals(200, result.getStatusCode().value());
        assertEquals("no-store", result.getHeaders().getCacheControl());
        var token = (TokenResponse) result.getBody();
        assertEquals("new-access", token.accessToken());
        assertEquals("rotated-refresh", token.refreshToken());
        assertTrue(token.expiresIn() > 0 && token.expiresIn() <= 300);
        assertTrue(form.get().contains("grant_type=refresh_token"));
        assertTrue(form.get().contains("refresh_token=old-refresh"));
        assertTrue(authorization.get().startsWith("Basic "));
        assertFalse(form.get().contains("server-secret"));
    }
    @Test void retainsPreviousRefreshTokenWhenProviderDoesNotRotateIt() {
        response = "{\"access_token\":\"new-access\",\"token_type\":\"Bearer\",\"expires_in\":300}";
        var result = controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true)
                .refresh(new BrowserSessionController.Request("old-refresh"));
        assertEquals("old-refresh", ((TokenResponse) result.getBody()).refreshToken());
    }
    @Test void invalidGrantNeedsLoginAndProviderOutageIsRetryable() {
        var controller = controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true);
        status = 400; response = "{\"error\":\"invalid_grant\"}";
        assertEquals(401, controller.refresh(new BrowserSessionController.Request("expired")).getStatusCode().value());
        status = 500; response = "{\"error\":\"server_error\"}";
        assertEquals(503, controller.refresh(new BrowserSessionController.Request("valid")).getStatusCode().value());
    }
    @Test void malformedRequestsNeverReachProvider() {
        var controller = controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true);
        for (var request : new BrowserSessionController.Request[] { null,
                new BrowserSessionController.Request(null), new BrowserSessionController.Request(" "),
                new BrowserSessionController.Request("x".repeat(16385)) }) {
            assertEquals(400, controller.refresh(request).getStatusCode().value());
            assertEquals(400, controller.logout(request, new MockHttpServletRequest()).getStatusCode().value());
        }
        assertNull(form.get());
    }
    @Test void logoutRevokesRefreshTokenAndInvalidatesLocalHttpSession() {
        var request = new MockHttpServletRequest();
        var session = (org.springframework.mock.web.MockHttpSession) request.getSession();
        var result = controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true)
                .logout(new BrowserSessionController.Request("latest-refresh"), request);
        assertEquals(204, result.getStatusCode().value());
        assertEquals("no-store", result.getHeaders().getCacheControl());
        assertTrue(session.isInvalid());
        assertTrue(form.get().contains("token=latest-refresh"));
        assertTrue(form.get().contains("token_type_hint=refresh_token"));
        assertTrue(authorization.get().startsWith("Basic "));
    }
    @Test void logoutSupportsPostClientAuthentication() {
        assertEquals(204, controller(ClientAuthenticationMethod.CLIENT_SECRET_POST, true)
                .logout(new BrowserSessionController.Request("token"), new MockHttpServletRequest()).getStatusCode().value());
        assertTrue(form.get().contains("client_id=browser-client"));
        assertTrue(form.get().contains("client_secret=server-secret"));
    }
    @Test void logoutReportsMissingRevocationAndProviderFailure() {
        assertEquals(503, controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, false)
                .logout(new BrowserSessionController.Request("token"), new MockHttpServletRequest()).getStatusCode().value());
        assertNull(form.get());
        status = 500;
        assertEquals(503, controller(ClientAuthenticationMethod.CLIENT_SECRET_BASIC, true)
                .logout(new BrowserSessionController.Request("token"), new MockHttpServletRequest()).getStatusCode().value());
    }
    @Test void debugRepresentationsDoNotDiscloseCredentials() {
        assertFalse(new TokenResponse("access-secret", "Bearer", 300, "refresh-secret").toString().contains("secret"));
        assertFalse(new BrowserSessionController.Request("refresh-secret").toString().contains("secret"));
    }
}
