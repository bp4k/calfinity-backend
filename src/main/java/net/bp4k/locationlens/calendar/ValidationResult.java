package net.bp4k.locationlens.calendar;

import java.util.Map;

/** Calendar date validation outcome with field-specific errors. */
public record ValidationResult(boolean valid, Map<String, String> errors) {
    public ValidationResult {
        errors = Map.copyOf(errors);
    }
}
