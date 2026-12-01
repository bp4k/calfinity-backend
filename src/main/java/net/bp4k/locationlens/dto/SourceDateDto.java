package net.bp4k.locationlens.dto;

/**
 * A date, and optionally a time, in an event's source calendar system. Only
 * Gregorian is supported so far.
 *
 * @param year  the year
 * @param month the month, 1 to 12
 * @param day   the day of the month
 * @param time  {@code HH:mm} or {@code HH:mm:ss}, in the request's time zone.
 *              Required for timed events, ignored for all-day events.
 */
public record SourceDateDto(
        int year,
        int month,
        int day,
        String time) {
}
