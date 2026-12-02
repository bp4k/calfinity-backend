package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarSystem;

/**
 * Body of {@code POST /api/v1/events/recurrence/preview}.
 *
 * @param allDay       whether the event is all-day
 * @param timeZone     IANA time zone ID, for example {@code Asia/Kolkata};
 *                     required
 * @param sourceSystem calendar system of all dates, including recurrence endDate;
 *                     GREGORIAN, HIJRI (Umm al-Qura), or MALAYALAM (Malayali)
 * @param sourceStart  start of the <b>first</b> occurrence; required
 * @param sourceEnd    end of the <b>first</b> occurrence (not of the
 *                     recurrence); required and not before
 *                     {@code sourceStart}. Every occurrence lasts as long as
 *                     the first.
 * @param recurrence   how the event repeats; null means a single occurrence
 */
public record RecurrencePreviewRequest(
        boolean allDay,
        String timeZone,
        CalendarSystem sourceSystem,
        SourceDateDto sourceStart,
        SourceDateDto sourceEnd,
        RecurrenceRuleDto recurrence) {
}
