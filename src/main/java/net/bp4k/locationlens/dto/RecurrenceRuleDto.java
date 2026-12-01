package net.bp4k.locationlens.dto;

import java.time.DayOfWeek;
import java.util.Set;

import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * How an event repeats. At least one of {@code occurrenceCount} and
 * {@code endDate} is required. When both are given, the recurrence stops at
 * whichever is reached first.
 *
 * @param frequency       how the event repeats; required
 * @param interval        repeat every this many days, weeks or months; at
 *                        least 1
 * @param daysOfWeek      the weekdays for {@code SELECTED_DAYS}, where it is
 *                        required and non-empty; must be empty or null for
 *                        every other frequency
 * @param occurrenceCount total number of occurrences, including the first;
 *                        at least 1 when given
 * @param endDate         last date on which an occurrence may start
 *                        (inclusive); its {@code time} is ignored
 */
public record RecurrenceRuleDto(
        RecurrenceFrequency frequency,
        int interval,
        Set<DayOfWeek> daysOfWeek,
        Integer occurrenceCount,
        SourceDateDto endDate) {
}
