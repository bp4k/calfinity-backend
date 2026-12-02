package net.bp4k.locationlens.calendar;

import java.time.LocalDate;
import java.time.LocalTime;

/** A Gregorian date and optional local time, without a time zone. */
public record GregorianDate(LocalDate date, LocalTime time) {
}
