package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HTTP contract of {@code POST /api/v1/events/recurrence/preview}. Test IDs
 * H1 to H5 match the approved plan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RecurrenceControllerTest {

    static final String PATH = "/api/v1/events/recurrence/preview";

    @Autowired
    private MockMvc mockMvc;

    /** Weekly, Mondays 10:00 to 11:00 in Asia/Kolkata, from 2025-06-02. */
    static String weeklyBody(String system, String frequency, int count) {
        return """
                {
                  "allDay": false,
                  "timeZone": "Asia/Kolkata",
                  "sourceSystem": "%s",
                  "sourceStart": {"year": 2025, "month": 6, "day": 2, "time": "10:00"},
                  "sourceEnd":   {"year": 2025, "month": 6, "day": 2, "time": "11:00"},
                  "recurrence": {
                    "frequency": "%s",
                    "interval": 1,
                    "daysOfWeek": [],
                    "occurrenceCount": %d,
                    "endDate": null
                  }
                }
                """.formatted(system, frequency, count);
    }

    private static MockHttpServletRequestBuilder previewRequest(String body) {
        return post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder signedIn(
            MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject("user")));
    }

    // H1
    @Test
    void missingOrInvalidTokenIsUnauthorized() throws Exception {
        mockMvc.perform(previewRequest(weeklyBody("GREGORIAN", "WEEKLY", 2)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(previewRequest(weeklyBody("GREGORIAN", "WEEKLY", 2))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    // H2
    @Test
    void weeklyPreviewReturnsOccurrences() throws Exception {
        mockMvc.perform(signedIn(previewRequest(weeklyBody("GREGORIAN", "WEEKLY", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].gregorianStart").value("2025-06-02T04:30:00Z"))
                .andExpect(jsonPath("$[0].gregorianEnd").value("2025-06-02T05:30:00Z"))
                .andExpect(jsonPath("$[1].gregorianStart").value("2025-06-09T04:30:00Z"))
                .andExpect(jsonPath("$[0].eventId").value(Matchers.nullValue()))
                .andExpect(jsonPath("$[0].allDay").value(false))
                .andExpect(jsonPath("$[0].sourceSystem").value("GREGORIAN"))
                .andExpect(jsonPath("$[1].sourceDate.year").value(2025))
                .andExpect(jsonPath("$[1].sourceDate.month").value(6))
                .andExpect(jsonPath("$[1].sourceDate.day").value(9))
                .andExpect(jsonPath("$[1].sourceDate.time").value("10:00"));
    }

    // H3
    @Test
    void unsupportedHijriYearIsBadRequest() throws Exception {
        mockMvc.perform(signedIn(previewRequest(weeklyBody("HIJRI", "WEEKLY", 2))))
                .andExpect(status().isBadRequest());
    }

    // H4
    @Test
    void malformedOrEmptyBodyIsBadRequest() throws Exception {
        mockMvc.perform(signedIn(previewRequest("{")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(signedIn(previewRequest("")))
                .andExpect(status().isBadRequest());
    }

    // H5
    @Test
    void unknownEnumNamesAreBadRequest() throws Exception {
        mockMvc.perform(signedIn(previewRequest(weeklyBody("GREGORIAN", "FORTNIGHTLY", 2))))
                .andExpect(status().isBadRequest());
        String badWeekday = weeklyBody("GREGORIAN", "SELECTED_DAYS", 2)
                .replace("\"daysOfWeek\": []", "\"daysOfWeek\": [\"FUNDAY\"]");
        mockMvc.perform(signedIn(previewRequest(badWeekday)))
                .andExpect(status().isBadRequest());
    }
}
