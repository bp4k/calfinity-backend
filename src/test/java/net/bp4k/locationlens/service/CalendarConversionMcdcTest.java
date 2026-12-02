package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.bp4k.locationlens.calendar.CalendarConverter;
import net.bp4k.locationlens.calendar.GregorianConverter;
import net.bp4k.locationlens.calendar.GregorianDate;
import net.bp4k.locationlens.calendar.HijriConverter;
import net.bp4k.locationlens.calendar.MalayalamConverter;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

/**
 * White-box tests for the conversion strategy decisions.
 *
 * <p>MC1 is A || B, where A is month below 1 and B is month above 12.
 * The pairs are (0, 1) for A and (13, 1) for B; the other condition
 * remains false. MC2 and MC3 are the forward and reverse checks for
 * month >= 9. CS1 compares one matching strategy with zero and two.
 */
class CalendarConversionMcdcTest {
    private final MalayalamConverter malayalam = new MalayalamConverter();

    @Test
    void mc1_monthBoundsIndependentlyRejectLowAndHighValues() {
        assertTrue(malayalam.validate(new SourceDate(1202, 1, 1, null)).valid());
        assertFalse(malayalam.validate(new SourceDate(1202, 0, 1, null)).valid());
        assertFalse(malayalam.validate(new SourceDate(1202, 13, 1, null)).valid());
        assertThrows(DateTimeException.class,
                () -> malayalam.toGregorian(new SourceDate(1202, 0, 1, null)));
        assertThrows(DateTimeException.class,
                () -> malayalam.toGregorian(new SourceDate(1202, 13, 1, null)));
    }

    @Test
    void mc2AndMc3_convertBothSidesOfInternalAprilYearBoundary() {
        SourceDate before = new SourceDate(1202, 8, 1, null);
        SourceDate after = new SourceDate(1202, 9, 1, null);
        assertEquals(LocalDate.of(2027, 3, 15), malayalam.toGregorian(before).date());
        assertEquals(LocalDate.of(2027, 4, 15), malayalam.toGregorian(after).date());
        SourceDate restoredBefore = malayalam.fromGregorian(new GregorianDate(LocalDate.of(2027, 3, 15), null));
        SourceDate restoredAfter = malayalam.fromGregorian(new GregorianDate(LocalDate.of(2027, 4, 15), null));
        assertEquals(1202, restoredBefore.getYear());
        assertEquals(8, restoredBefore.getMonth());
        assertEquals(1202, restoredAfter.getYear());
        assertEquals(9, restoredAfter.getMonth());
    }

    @Test
    void cs1_requiresExactlyOneMatchingConverter() {
        CalendarConverter gregorian = new GregorianConverter();
        CalendarConversionService valid = new CalendarConversionService(List.of(gregorian, new HijriConverter()));
        assertSame(gregorian, valid.getConverter(CalendarSystem.GREGORIAN));
        assertThrows(IllegalStateException.class, () -> valid.getConverter(CalendarSystem.MALAYALAM));
        CalendarConversionService duplicate = new CalendarConversionService(List.of(gregorian, new GregorianConverter()));
        assertThrows(IllegalStateException.class, () -> duplicate.getConverter(CalendarSystem.GREGORIAN));
        assertThrows(NullPointerException.class, () -> valid.getConverter(null));
    }

    @Test
    void converterValidationDistinguishesNullValidAndInvalidDates() {
        List<CalendarConverter> converters = List.of(
                new GregorianConverter(), new HijriConverter(), malayalam);
        List<SourceDate> valid = List.of(new SourceDate(2024, 2, 29, null),
                new SourceDate(1445, 9, 1, null), new SourceDate(1202, 1, 1, null));
        List<SourceDate> invalid = List.of(new SourceDate(2023, 2, 29, null),
                new SourceDate(1445, 1, 30, null), new SourceDate(1202, 1, 33, null));
        for (int i = 0; i < converters.size(); i++) {
            CalendarConverter converter = converters.get(i);
            assertFalse(converter.validate(null).valid());
            assertTrue(converter.validate(valid.get(i)).valid());
            assertFalse(converter.validate(invalid.get(i)).errors().isEmpty());
            assertThrows(NullPointerException.class, () -> converter.toGregorian(null));
        }
    }

    @Test
    void malayalamRejectsOverflowAndGregorianDatesOutsideItsRange() {
        assertThrows(DateTimeException.class,
                () -> malayalam.toGregorian(new SourceDate(Integer.MAX_VALUE, 9, 1, null)));
        assertThrows(DateTimeException.class,
                () -> malayalam.fromGregorian(new GregorianDate(LocalDate.of(9999, 1, 1), null)));
    }
}
