package net.bp4k.locationlens.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.dto.RecurrencePreviewRequest;
import net.bp4k.locationlens.service.RecurrenceService;

/**
 * Recurrence endpoints, under {@code /api/v1/events/recurrence}. The spec
 * names {@code /api/events/...}. The {@code /api/v1} prefix is required
 * because {@code SecurityConfig} applies bearer-token authentication only to
 * {@code /api/v1/**}.
 */
@RestController
@RequestMapping("/api/v1/events/recurrence")
public class RecurrenceController {

    private final RecurrenceService recurrenceService;

    public RecurrenceController(RecurrenceService recurrenceService) {
        this.recurrenceService = recurrenceService;
    }

    /**
     * {@code POST /api/v1/events/recurrence/preview}: expands a recurrence
     * rule into its occurrences without saving anything. Any signed-in user
     * may call it. See {@link RecurrenceService#previewRecurrence} for the
     * rules.
     *
     * @return 200 with the occurrences; 400 for an invalid or unsupported
     *         request, or one that would produce too many occurrences; 401
     *         without a valid token
     */
    @PostMapping("/preview")
    public List<EventOccurrenceResponse> previewRecurrence(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody RecurrencePreviewRequest request) {
        return recurrenceService.previewRecurrence(jwt.getSubject(), request);
    }
}
