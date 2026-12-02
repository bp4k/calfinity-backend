package net.bp4k.locationlens.calendar;

import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

/** Strategy for conversion between one source calendar and Gregorian dates. */
public interface CalendarConverter {
    /** Returns whether this strategy handles the given calendar system. */
    boolean supports(CalendarSystem system);

    /** Converts a valid source date without changing its local time. */
    GregorianDate toGregorian(SourceDate sourceDate);

    /** Converts a Gregorian date without changing its local time. */
    SourceDate fromGregorian(GregorianDate date);

    /** Returns validation errors instead of converting an invalid source date. */
    ValidationResult validate(SourceDate sourceDate);
}
