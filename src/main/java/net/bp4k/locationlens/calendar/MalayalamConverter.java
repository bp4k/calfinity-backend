package net.bp4k.locationlens.calendar;

import java.time.DateTimeException;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.time4j.PlainDate;
import net.time4j.calendar.hindu.HinduCalendar;
import net.time4j.calendar.hindu.HinduDay;
import net.time4j.calendar.hindu.HinduEra;
import net.time4j.calendar.hindu.HinduMonth;
import net.time4j.calendar.hindu.HinduRule;
import net.time4j.calendar.hindu.HinduVariant;
import net.time4j.engine.ChronoException;

/** Converts Kollam current years and Chingam-first months using Time4J's Malayali rule. */
@Component
public class MalayalamConverter implements CalendarConverter {
    private static final HinduVariant VARIANT = HinduRule.MALAYALI.variant();
    private static final int TIME4J_KOLLAM_YEAR_OFFSET = 1647;

    @Override
    public boolean supports(CalendarSystem system) {
        return system == CalendarSystem.MALAYALAM;
    }

    @Override
    public GregorianDate toGregorian(SourceDate sourceDate) {
        Objects.requireNonNull(sourceDate, "Source date is required");
        int month = sourceDate.getMonth();
        // MC1: A = month < 1, B = month > 12.
        if (month < 1 || month > 12) throw new DateTimeException("Malayalam month must be 1 to 12");
        try {
            int rasi = (month + 3) % 12 + 1;
            // MC2: month >= 9 crosses Time4J's April-based year boundary.
            int year = Math.addExact(sourceDate.getYear(), TIME4J_KOLLAM_YEAR_OFFSET + (month >= 9 ? 1 : 0));
            HinduCalendar converted = HinduCalendar.of(VARIANT, HinduEra.KOLLAM, year,
                    HinduMonth.ofSolar(rasi), HinduDay.valueOf(sourceDate.getDay()));
            return new GregorianDate(converted.transform(PlainDate.axis()).toTemporalAccessor(), sourceDate.getTime());
        } catch (IllegalArgumentException | ArithmeticException | ChronoException error) {
            throw new DateTimeException("Invalid or unsupported Malayalam date", error);
        }
    }

    @Override
    public SourceDate fromGregorian(GregorianDate date) {
        Objects.requireNonNull(date, "Gregorian date is required");
        try {
            HinduCalendar converted = PlainDate.from(Objects.requireNonNull(date.date(), "Gregorian date is required"))
                    .transform(HinduCalendar.family(), VARIANT);
            int month = (converted.getMonth().getRasi() + 7) % 12 + 1;
            // MC3: reverse the April-based year adjustment for months 9-12.
            int year = converted.getYear() - TIME4J_KOLLAM_YEAR_OFFSET - (month >= 9 ? 1 : 0);
            return new SourceDate(year, month, converted.getDayOfMonth().getValue(), date.time());
        } catch (IllegalArgumentException | ArithmeticException | ChronoException error) {
            throw new DateTimeException("Gregorian date is outside the Malayalam calendar range", error);
        }
    }

    @Override
    public ValidationResult validate(SourceDate sourceDate) {
        if (sourceDate == null) return new ValidationResult(false, Map.of("date", "Date is required."));
        try {
            toGregorian(sourceDate);
            return new ValidationResult(true, Map.of());
        } catch (DateTimeException error) {
            return new ValidationResult(false, Map.of("date", error.getMessage()));
        }
    }
}
