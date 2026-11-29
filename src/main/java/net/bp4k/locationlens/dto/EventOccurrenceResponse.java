package net.bp4k.locationlens.dto;

import java.time.Instant;
import net.bp4k.locationlens.enums.CalendarSystem;

/** All-day boundaries are Gregorian dates represented at UTC midnight; end is exclusive. */
public record EventOccurrenceResponse(
        String eventId, String calendarId, String title, String description,
        String location, Instant gregorianStart, Instant gregorianEnd,
        boolean allDay, CalendarSystem sourceSystem, SourceDateDto sourceDate) {
}
