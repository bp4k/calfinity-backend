package net.bp4k.locationlens.controller;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import com.fasterxml.jackson.annotation.JsonProperty;
import net.bp4k.locationlens.dto.TokenResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2RefreshTokenGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientRefreshTokenTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Refresh credentials remain in browser memory; only this server authenticates the confidential client. */
@RestController
@RequestMapping("/api/v1/session")
public class BrowserSessionController {
    private final ClientRegistrationRepository registrations;
    private final RestClient http;
    private final RestClientRefreshTokenTokenResponseClient refresh = new RestClientRefreshTokenTokenResponseClient();

    public BrowserSessionController(ClientRegistrationRepository registrations) {
        this.registrations = registrations;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(factory).build();
        refresh.setRestClient(RestClient.builder().requestFactory(factory).messageConverters(converters -> {
            converters.clear();
            converters.add(new FormHttpMessageConverter());
            converters.add(new OAuth2AccessTokenResponseHttpMessageConverter());
        }).defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build());
    }

    public record Request(@JsonProperty("refresh_token") String refreshToken) {
        @Override public String toString() { return "SessionCredentials[redacted]"; }
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody Request request) {
        if (!valid(request)) return failure(400, "A refresh token is required.");
        try {
            var registration = registrations.findByRegistrationId("common-idp");
            var previous = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                    "refresh-request", Instant.EPOCH, Instant.EPOCH.plusSeconds(1));
            var result = refresh.getTokenResponse(new OAuth2RefreshTokenGrantRequest(registration, previous,
                    new OAuth2RefreshToken(request.refreshToken(), Instant.EPOCH)));
            var access = result.getAccessToken();
            String next = result.getRefreshToken() == null
                    ? request.refreshToken() : result.getRefreshToken().getTokenValue();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new TokenResponse(access.getTokenValue(), "Bearer",
                    Math.max(0, Duration.between(Instant.now(), access.getExpiresAt()).getSeconds()), next));
        } catch (OAuth2AuthorizationException error) {
            boolean expired = Set.of("invalid_grant", "invalid_token", "invalid_request").contains(error.getError().getErrorCode());
            return failure(expired ? 401 : 503, expired ? "Sign in again." : "Session refresh is temporarily unavailable.");
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestBody Request request, HttpServletRequest servlet) {
        if (!valid(request)) return failure(400, "A refresh token is required.");
        var session = servlet.getSession(false);
        if (session != null) session.invalidate();
        var registration = registrations.findByRegistrationId("common-idp");
        Object endpoint = registration.getProviderDetails().getConfigurationMetadata().get("revocation_endpoint");
        if (!(endpoint instanceof String uri))
            return failure(503, "Token revocation is unavailable; local credentials must be cleared.");
        var form = new LinkedMultiValueMap<String, String>();
        form.add("token", request.refreshToken());
        form.add("token_type_hint", "refresh_token");
        var call = http.post().uri(uri).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        if (ClientAuthenticationMethod.CLIENT_SECRET_BASIC.equals(registration.getClientAuthenticationMethod()))
            call.headers(headers -> headers.setBasicAuth(registration.getClientId(), registration.getClientSecret()));
        else {
            form.add("client_id", registration.getClientId());
            if (ClientAuthenticationMethod.CLIENT_SECRET_POST.equals(registration.getClientAuthenticationMethod()))
                form.add("client_secret", registration.getClientSecret());
        }
        try {
            call.body(form).retrieve().toBodilessEntity();
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        } catch (RestClientException error) {
            return failure(503, "Signed out locally; server revocation could not be confirmed.");
        }
    }

    private static boolean valid(Request request) {
        return request != null && request.refreshToken() != null
                && !request.refreshToken().isBlank() && request.refreshToken().length() <= 16384;
    }

    private static ResponseEntity<?> failure(int status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Map.of("code", "SESSION_FAILED", "message", message));
    }
}
