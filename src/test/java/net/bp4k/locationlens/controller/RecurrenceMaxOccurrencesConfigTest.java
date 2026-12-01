package net.bp4k.locationlens.controller;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers
        .status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * D: the {@code max-occurrences} property really reaches the service. It is
 * set to 2 here, so 2 occurrences succeed and 3 are rejected.
 */
@SpringBootTest(properties =
        "net.bp4k.locationlens.recurrence.max-occurrences=2")
@AutoConfigureMockMvc
class RecurrenceMaxOccurrencesConfigTest {

    @Autowired
    private MockMvc mockMvc;

    private void expectStatus(int count, int status) throws Exception {
        mockMvc.perform(post(RecurrenceControllerTest.PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RecurrenceControllerTest.weeklyBody(
                                "GREGORIAN", "WEEKLY", count))
                        .with(jwt().jwt(token -> token.subject("user"))))
                .andExpect(status().is(status));
    }

    @Test
    void configuredMaximumIsEnforced() throws Exception {
        expectStatus(2, 200);
        expectStatus(3, 400);
    }
}
