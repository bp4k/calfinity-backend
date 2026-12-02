package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarSystem;

public record EventResponse(
        String id, String calendarId, String title, String description,
        String location, boolean allDay, String timeZone,
        CalendarSystem sourceSystem, SourceDateDto sourceStart,
        SourceDateDto sourceEnd, RecurrenceRuleDto recurrence, long version) {
}
