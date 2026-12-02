package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarSystem;

public record UpdateEventRequest(
        String calendarId, String title, String description, String location,
        Boolean allDay, String timeZone, CalendarSystem sourceSystem,
        SourceDateDto sourceStart, SourceDateDto sourceEnd, RecurrenceRuleDto recurrence, Long version) {
    public CreateEventRequest eventFields() {
        return new CreateEventRequest(calendarId, title, description, location, allDay,
                timeZone, sourceSystem, sourceStart, sourceEnd, recurrence);
    }
}
