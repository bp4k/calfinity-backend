package net.bp4k.locationlens.service;

import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;

import net.bp4k.locationlens.calendar.CalendarConverter;
import net.bp4k.locationlens.calendar.GregorianDate;
import net.bp4k.locationlens.calendar.ValidationResult;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

/** Selects the strategy for a source calendar. */
@Service
public class CalendarConversionService {
    private final List<CalendarConverter> converters;

    /** Receives the available Spring-managed calendar strategies. */
    public CalendarConversionService(List<CalendarConverter> converters) {
        this.converters = List.copyOf(converters);
    }

    /** Converts a source date using its calendar's strategy. */
    public GregorianDate toGregorian(SourceDate sourceDate, CalendarSystem system) {
        return getConverter(system).toGregorian(sourceDate);
    }

    /** Converts a Gregorian date to the requested calendar. */
    public SourceDate fromGregorian(GregorianDate date, CalendarSystem system) {
        return getConverter(system).fromGregorian(date);
    }

    /** Validates a source date against the selected calendar. */
    public ValidationResult validateSourceDate(SourceDate sourceDate, CalendarSystem system) {
        return getConverter(system).validate(sourceDate);
    }

    /** Returns the unique matching strategy, rejecting missing or ambiguous registrations. */
    public CalendarConverter getConverter(CalendarSystem system) {
        Objects.requireNonNull(system, "Calendar system is required");
        List<CalendarConverter> matches = converters.stream()
                .filter(converter -> converter.supports(system)).toList();
        // CS1: exactly one matching strategy is required.
        if (matches.size() != 1) {
            throw new IllegalStateException("Expected one converter for " + system + ", found " + matches.size());
        }
        return matches.getFirst();
    }
}
