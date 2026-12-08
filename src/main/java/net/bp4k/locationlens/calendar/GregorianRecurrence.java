package net.bp4k.locationlens.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * Expands a Gregorian recurrence rule into occurrence start dates. This is
 * the date logic only: no times, time zones or request handling (see
 * {@code RecurrenceService}).
 *
 * <p>Rules:
 * <ul>
 *   <li>{@code start} is always the first occurrence.</li>
 *   <li>{@code DAILY}: every {@code interval} days.</li>
 *   <li>{@code WEEKLY}: {@code start}'s weekday, every {@code interval}
 *       weeks.</li>
 *   <li>{@code SELECTED_DAYS}: each day in {@code daysOfWeek}, every
 *       {@code interval} weeks. Weeks run Monday to Sunday and are counted
 *       from the week containing {@code start}.</li>
 *   <li>{@code MONTHLY}: {@code start}'s day of the month, every
 *       {@code interval} months. A month without that day (for example,
 *       the 31st in April) is skipped, and does not count towards
 *       {@code count}.</li>
 *   <li>{@code YEARLY}: the original month/day every {@code interval} years.
 *       Years without that date are skipped without consuming the count.</li>
 *   <li>Generation stops once {@code count} dates are produced, the next
 *       date would be after {@code until}, or {@code limit} dates are
 *       produced, whichever comes first.</li>
 * </ul>
 */
public final class GregorianRecurrence {

    private GregorianRecurrence() {
    }

    /**
     * Occurrence start dates in order.
     *
     * @param start      first occurrence; must not be null
     * @param frequency  must not be null
     * @param interval   at least 1
     * @param daysOfWeek required and non-empty for {@code SELECTED_DAYS},
     *                   and must contain {@code start}'s weekday; ignored
     *                   otherwise
     * @param count      total occurrences including {@code start}, or null
     *                   for no count limit; at least 1 when given
     * @param until      last allowed date (inclusive), or null for no end
     *                   date
     * @param limit      hard cap on the number of dates returned; at least 1.
     *                   Callers pass their maximum plus one to detect a rule
     *                   that produces too many.
     * @return the dates, never more than {@code limit}
     * @throws IllegalArgumentException when an argument breaks the rules
     *         above, or when both {@code count} and {@code until} are null
     */
    public static List<LocalDate> dates(
            LocalDate start,
            RecurrenceFrequency frequency,
            int interval,
            Set<DayOfWeek> daysOfWeek,
            Integer count,
            LocalDate until,
            int limit) {
        validate(start, frequency, interval, daysOfWeek, count, until, limit);

        // Stop at whichever comes first: the count or the hard cap.
        // GD1: count == null (single condition)
        int maximum = count == null ? limit : Math.min(count, limit);
        // GD2: frequency, 5 outcomes. A switch expression (not a statement)
        // so a new RecurrenceFrequency fails to compile until handled, and
        // the compiler's unreachable default is not a coverage branch.
        List<LocalDate> dates = switch (frequency) {
            case DAILY -> everyNDays(start, interval, until, maximum);
            case WEEKLY -> everyNDays(start, 7L * interval, until, maximum);
            case SELECTED_DAYS -> selectedDays(
                    start, interval, daysOfWeek, until, maximum);
            case MONTHLY -> monthly(start, interval, until, maximum);
            case YEARLY -> yearly(start, interval, until, maximum);
        };
        return List.copyOf(dates);
    }

    /**
     * Expands years anchored to the original month/day, skipping invalid dates.
     * Skipped years do not consume the count; dates never drift after a skip.
     *
     * @param start first occurrence and permanent month/day anchor
     * @param interval positive number of Gregorian years between candidates
     * @param until inclusive last allowed date, or null
     * @param maximum maximum number of actual occurrences to return
     * @return ordered valid dates, including the start
     * @throws java.time.DateTimeException if a required year is unsupported
     * @throws ArithmeticException if year arithmetic overflows
     */
    private static List<LocalDate> yearly(LocalDate start, int interval,
            LocalDate until, int maximum) {
        List<LocalDate> dates = new ArrayList<>();
        // GY1: dates.size() < maximum (single condition).
        for (long year = start.getYear(); dates.size() < maximum;
                year = Math.addExact(year, interval)) {
            // GY2: A = until != null, B = year > until.getYear().
            if (until != null && year > until.getYear()) break;
            YearMonth month = YearMonth.of(Math.toIntExact(year), start.getMonth());
            // Validate the year independently: only a missing day may be skipped.
            // GY3: original day is absent from this year's month (single condition).
            if (!month.isValidDay(start.getDayOfMonth())) continue;
            LocalDate candidate = month.atDay(start.getDayOfMonth());
            // GY4: A = until != null, B = candidate.isAfter(until).
            if (until != null && candidate.isAfter(until)) break;
            dates.add(candidate);
        }
        return List.copyOf(dates);
    }

    /** DAILY and WEEKLY: a fixed step of {@code step} days. */
    private static List<LocalDate> everyNDays(LocalDate start, long step,
            LocalDate until, int maximum) {
        List<LocalDate> dates = new ArrayList<>();
        // GD3: A = dates.size() < maximum, B = !isAfterUntil(date, until)
        for (LocalDate date = start;
                dates.size() < maximum && !isAfterUntil(date, until);
                date = date.plusDays(step)) {
            dates.add(date);
        }
        return dates;
    }

    /**
     * SELECTED_DAYS: the chosen weekdays of every {@code interval}-th
     * Monday-to-Sunday week, counted from the week containing the start.
     */
    private static List<LocalDate> selectedDays(LocalDate start, int interval,
            Set<DayOfWeek> daysOfWeek, LocalDate until, int maximum) {
        List<LocalDate> dates = new ArrayList<>();
        // Sorted Monday first, so dates within a week come out in order.
        List<DayOfWeek> days = daysOfWeek.stream().sorted().toList();
        LocalDate firstMonday =
                start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (long week = 0; ; week += interval) {
            LocalDate monday = firstMonday.plusWeeks(week);
            for (DayOfWeek day : days) {
                LocalDate date = monday.plusDays(day.getValue() - 1L);
                // The start week can contain selected days before the start.
                // GD4: date.isBefore(start) (single condition)
                if (date.isBefore(start)) {
                    continue;
                }
                // Days are in order, so every later date is past until too.
                // GD5: isAfterUntil(date, until) (see GD11)
                if (isAfterUntil(date, until)) {
                    return dates;
                }
                dates.add(date);
                // GD6: dates.size() >= maximum (single condition)
                if (dates.size() >= maximum) {
                    return dates;
                }
            }
        }
    }

    /**
     * MONTHLY: the start's day of the month, every {@code interval} months.
     * A month without that day is skipped and does not count. This always
     * ends: the start's own month comes round again within 12 steps, and it
     * always has the day.
     */
    private static List<LocalDate> monthly(LocalDate start, int interval,
            LocalDate until, int maximum) {
        List<LocalDate> dates = new ArrayList<>();
        YearMonth firstMonth = YearMonth.from(start);
        int dayOfMonth = start.getDayOfMonth();
        for (long step = 0; ; step += interval) {
            YearMonth month = firstMonth.plusMonths(step);
            // Checked before the skip, so a skipped month after until ends
            // the loop instead of being passed over.
            // GD7: isAfterUntil(first of month, until) (see GD11)
            if (isAfterUntil(month.atDay(1), until)) {
                return dates;
            }
            // GD8: !month.isValidDay(dayOfMonth) (single condition)
            if (!month.isValidDay(dayOfMonth)) {
                continue; // For example, the 31st in April: skip the month.
            }
            LocalDate date = month.atDay(dayOfMonth);
            // GD9: isAfterUntil(date, until): the month starts on or before
            // until, but its occurrence is after it (see GD11)
            if (isAfterUntil(date, until)) {
                return dates;
            }
            dates.add(date);
            // GD10: dates.size() >= maximum (single condition)
            if (dates.size() >= maximum) {
                return dates;
            }
        }
    }

    // GD11: A = until != null, B = date.isAfter(until)
    private static boolean isAfterUntil(LocalDate date, LocalDate until) {
        return until != null && date.isAfter(until);
    }

    private static void validate(LocalDate start,
            RecurrenceFrequency frequency, int interval,
            Set<DayOfWeek> daysOfWeek, Integer count, LocalDate until,
            int limit) {
        // GD12: A = start == null, B = frequency == null
        if (start == null || frequency == null) {
            throw new IllegalArgumentException("start and frequency are required");
        }
        // GD13: interval < 1 (single condition)
        if (interval < 1) {
            throw new IllegalArgumentException("interval must be at least 1");
        }
        // GD14: A = count != null, B = count < 1
        if (count != null && count < 1) {
            throw new IllegalArgumentException("count must be at least 1");
        }
        // GD15: A = count == null, B = until == null
        if (count == null && until == null) {
            throw new IllegalArgumentException(
                    "count or until is required, otherwise the rule never ends");
        }
        // GD16: A = until != null, B = until.isBefore(start)
        if (until != null && until.isBefore(start)) {
            throw new IllegalArgumentException("until must not be before start");
        }
        // GD17: limit < 1 (single condition)
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        // GD18: A = frequency == SELECTED_DAYS, B = daysOfWeek == null,
        //       C = daysOfWeek.isEmpty(), D = !daysOfWeek.contains(start's day)
        if (frequency == RecurrenceFrequency.SELECTED_DAYS
                && (daysOfWeek == null || daysOfWeek.isEmpty()
                        || !daysOfWeek.contains(start.getDayOfWeek()))) {
            throw new IllegalArgumentException(
                    "SELECTED_DAYS needs daysOfWeek including the start's weekday");
        }
    }
}
