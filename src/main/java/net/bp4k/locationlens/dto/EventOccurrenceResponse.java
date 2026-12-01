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
 *                       00:00:00 on its first day in the event's time zone.
 * @param gregorianEnd   when this occurrence ends. For all-day events,
 *                       23:59:59 on its last day in the event's time zone.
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
        SourceDateDto sourceDate) {
}
