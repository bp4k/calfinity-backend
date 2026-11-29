package net.bp4k.locationlens.controller;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserControllerTest {
    @Autowired private Environment environment;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private JwtDecoder decoder;

    private Jwt.Builder token() {
        return Jwt.withTokenValue("valid-token").header("alg", "RS256")
                .subject("keycloak-user-123").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300));
    }

    private HttpResponse<String> request(String path, String bearer) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(
                "http://localhost:" + environment.getProperty("local.server.port") + path));
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private JsonNode profile(Jwt jwt) throws Exception {
        when(decoder.decode("valid-token")).thenReturn(jwt);
        HttpResponse<String> response = request("/api/users/me", "valid-token");
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("set-cookie").isEmpty());
        return mapper.readTree(response.body());
    }

    @Test
    void returnsContractProfileOnFirstAndRepeatedRequests() throws Exception {
        Jwt jwt = token().claim("email", "shuo@example.com")
                .claim("name", "Shuo Zhang").build();
        JsonNode result = profile(jwt);
        assertEquals(3, result.size());
        assertEquals("keycloak-user-123", result.get("id").asText());
        assertEquals("shuo@example.com", result.get("email").asText());
        assertEquals("Shuo Zhang", result.get("displayName").asText());
        assertEquals(result, profile(jwt));
    }

    @Test
    void combinesGivenAndFamilyNamesWhenNameIsBlank() throws Exception {
        JsonNode result = profile(token().claim("name", " ")
                .claim("given_name", " Shuo ").claim("family_name", " Zhang ").build());
        assertEquals("Shuo Zhang", result.get("displayName").asText());
    }

    @Test
    void usesAvailableFamilyName() throws Exception {
        assertEquals("Zhang", profile(token().claim("family_name", "Zhang").build())
                .get("displayName").asText());
    }

    @Test
    void fallsBackToUsernameWithoutInventingEmail() throws Exception {
        JsonNode result = profile(token().claim("preferred_username", "shuo").build());
        assertEquals("shuo", result.get("displayName").asText());
        assertTrue(result.get("email").isNull());
    }

    @Test
    void fallsBackToSubjectWhenOptionalClaimsAreAbsent() throws Exception {
        assertEquals("keycloak-user-123", profile(token().build()).get("displayName").asText());
    }

    @Test
    void rejectsMissingTokenWithoutLoginRedirect() throws Exception {
        HttpResponse<String> result = request("/api/users/me", null);
        assertEquals(401, result.statusCode());
        assertTrue(result.headers().firstValue("location").isEmpty());
        assertEquals("INVALID_TOKEN", mapper.readTree(result.body()).get("code").asText());
    }

    @Test
    void rejectsInvalidToken() throws Exception {
        when(decoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid token"));
        HttpResponse<String> result = request("/api/users/me", "invalid-token");
        assertEquals(401, result.statusCode());
        assertEquals("INVALID_TOKEN", mapper.readTree(result.body()).get("code").asText());
    }

    @Test
    void rejectsTokenWithoutUsableSubject() throws Exception {
        when(decoder.decode("valid-token")).thenReturn(token().subject(" ").build());
        HttpResponse<String> result = request("/api/users/me", "valid-token");
        assertEquals(401, result.statusCode());
        assertEquals("INVALID_TOKEN", mapper.readTree(result.body()).get("code").asText());
    }

    @Test
    void preservesExistingProfileEndpoint() throws Exception {
        when(decoder.decode("valid-token")).thenReturn(token()
                .claim("given_name", "Shuo").claim("family_name", "Zhang")
                .claim("email", "shuo@example.com").build());
        HttpResponse<String> response = request("/api/v1/me", "valid-token");
        assertEquals(200, response.statusCode());
        JsonNode result = mapper.readTree(response.body());
        assertEquals("Shuo", result.get("first_name").asText());
        assertEquals("Zhang", result.get("last_name").asText());
        assertEquals(3, result.size());
    }
}
