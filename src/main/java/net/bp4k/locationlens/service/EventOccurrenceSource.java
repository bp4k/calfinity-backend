package net.bp4k.locationlens.service;

import java.time.Instant;
import java.util.List;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;

/**
 * Integration point for event storage and recurrence generation.
 * Implement as one Spring bean when the event repository is available.
 * Return active occurrences overlapping [start, end), including occurrences
 * that begin before start. Expand recurrence in the original calendar system.
 * A recurring occurrence keeps its parent eventId; its start distinguishes it.
 */
public interface EventOccurrenceSource {
    List<EventOccurrenceResponse> findOccurrences(String calendarId, Instant start, Instant end);
}
