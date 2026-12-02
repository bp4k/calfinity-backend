package net.bp4k.locationlens.calendar;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

/** Converts proleptic ISO Gregorian dates without applying a time zone. */
@Component
public class GregorianConverter implements CalendarConverter {
    @Override
    public boolean supports(CalendarSystem system) {
        return system == CalendarSystem.GREGORIAN;
    }

    @Override
    public GregorianDate toGregorian(SourceDate sourceDate) {
        Objects.requireNonNull(sourceDate, "Source date is required");
        return new GregorianDate(LocalDate.of(sourceDate.getYear(), sourceDate.getMonth(), sourceDate.getDay()),
                sourceDate.getTime());
    }

    @Override
    public SourceDate fromGregorian(GregorianDate date) {
        LocalDate value = Objects.requireNonNull(date.date(), "Gregorian date is required");
        return new SourceDate(value.getYear(), value.getMonthValue(), value.getDayOfMonth(), date.time());
    }

    @Override
    public ValidationResult validate(SourceDate sourceDate) {
        if (sourceDate == null) return new ValidationResult(false, Map.of("date", "Date is required."));
        try {
            toGregorian(sourceDate);
            return new ValidationResult(true, Map.of());
        } catch (DateTimeException error) {
            return new ValidationResult(false, Map.of("date", "Invalid Gregorian date: " + error.getMessage()));
        }
    }
}
