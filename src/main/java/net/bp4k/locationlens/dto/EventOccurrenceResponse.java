package net.bp4k.locationlens.dto;

import java.time.Instant;

import net.bp4k.locationlens.enums.CalendarSystem;

/**
 * One occurrence of an event.
 *
 * <p>In a recurrence preview nothing is saved, so {@code eventId},
 * {@code calendarId}, {@code title}, {@code description} and
 * {@code location} are always null.
 *
 * @param eventId        the event's ID; null in a preview
 * @param calendarId     the calendar's ID; null in a preview
 * @param title          the event's title; null in a preview
 * @param description    the event's description; null in a preview
 * @param location       the event's location; null in a preview
 * @param gregorianStart when this occurrence starts. For all-day events,
 *                       UTC midnight on its first floating date.
 * @param gregorianEnd   when this occurrence ends. For all-day events,
 *                       exclusive UTC midnight after its final floating date.
 * @param allDay         whether the event is all-day
 * @param sourceSystem   calendar system of {@code sourceDate}
 * @param sourceDate     this occurrence's start, in the source calendar system
 */
public record EventOccurrenceResponse(
        String eventId,
        String calendarId,
        String title,
        String description,
        String location,
        Instant gregorianStart,
        Instant gregorianEnd,
        boolean allDay,
        CalendarSystem sourceSystem,
        SourceDateDto sourceDate,
        boolean recurring) {
    public EventOccurrenceResponse(String eventId, String calendarId, String title,
            String description, String location, Instant gregorianStart, Instant gregorianEnd,
            boolean allDay, CalendarSystem sourceSystem, SourceDateDto sourceDate) {
        this(eventId, calendarId, title, description, location, gregorianStart,
                gregorianEnd, allDay, sourceSystem, sourceDate, false);
    }
}
