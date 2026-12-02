package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarSystem;

public record CreateEventRequest(
        String calendarId, String title, String description, String location,
        Boolean allDay, String timeZone, CalendarSystem sourceSystem,
        SourceDateDto sourceStart, SourceDateDto sourceEnd, RecurrenceRuleDto recurrence) {
}
