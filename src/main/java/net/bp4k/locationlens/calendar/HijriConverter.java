package net.bp4k.locationlens.calendar;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

/** Converts using the JDK's Umm al-Qura Hijri calendar data. */
@Component
public class HijriConverter implements CalendarConverter {
    @Override
    public boolean supports(CalendarSystem system) {
        return system == CalendarSystem.HIJRI;
    }

    @Override
    public GregorianDate toGregorian(SourceDate sourceDate) {
        Objects.requireNonNull(sourceDate, "Source date is required");
        // Guard JDK data bounds explicitly: some JDKs throw an array-index error beyond year 1600.
        java.time.chrono.HijrahChronology.INSTANCE.range(ChronoField.YEAR_OF_ERA)
                .checkValidValue(sourceDate.getYear(), ChronoField.YEAR_OF_ERA);
        return new GregorianDate(LocalDate.from(HijrahDate.of(
                sourceDate.getYear(), sourceDate.getMonth(), sourceDate.getDay())), sourceDate.getTime());
    }

    @Override
    public SourceDate fromGregorian(GregorianDate date) {
        HijrahDate converted = HijrahDate.from(Objects.requireNonNull(date.date(), "Gregorian date is required"));
        return new SourceDate(converted.get(ChronoField.YEAR_OF_ERA), converted.get(ChronoField.MONTH_OF_YEAR),
                converted.get(ChronoField.DAY_OF_MONTH), date.time());
    }

    @Override
    public ValidationResult validate(SourceDate sourceDate) {
        if (sourceDate == null) return new ValidationResult(false, Map.of("date", "Date is required."));
        try {
            toGregorian(sourceDate);
            return new ValidationResult(true, Map.of());
        } catch (DateTimeException error) {
            return new ValidationResult(false, Map.of("date", "Invalid Umm al-Qura date: " + error.getMessage()));
        }
    }
}
