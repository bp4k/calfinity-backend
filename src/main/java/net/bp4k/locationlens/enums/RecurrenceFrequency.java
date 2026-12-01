package net.bp4k.locationlens.enums;

/**
 * How a recurring event repeats. Every frequency repeats every
 * {@code interval} units, counted from the first occurrence.
 */
public enum RecurrenceFrequency {
    /** Every {@code interval} days. */
    DAILY,
    /** On the first occurrence's weekday, every {@code interval} weeks. */
    WEEKLY,
    /** On each day in {@code daysOfWeek}, every {@code interval} weeks. */
    SELECTED_DAYS,
    /**
     * On the first occurrence's day of the month, every {@code interval}
     * months. A month without that day is skipped.
     */
    MONTHLY
}
