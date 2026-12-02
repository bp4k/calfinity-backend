package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import net.bp4k.locationlens.calendar.GregorianDate;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;

@SpringBootTest
class CalendarConversionBlackBoxTest {
    @Autowired CalendarConversionService conversion;

    @Test
    void convertsKnownDatesAndPreservesTimeInBothDirections() {
        assertRoundTrip(CalendarSystem.GREGORIAN, 2024, 2, 29, LocalDate.of(2024, 2, 29));
        assertRoundTrip(CalendarSystem.HIJRI, 1445, 9, 1, LocalDate.of(2024, 3, 11));
        assertRoundTrip(CalendarSystem.MALAYALAM, 1202, 1, 1, LocalDate.of(2026, 8, 18));
        assertRoundTrip(CalendarSystem.MALAYALAM, 1201, 12, 32, LocalDate.of(2026, 8, 17));
        assertRoundTrip(CalendarSystem.MALAYALAM, 1202, 9, 1, LocalDate.of(2027, 4, 15));
    }

    @Test
    void validatesLeapYearsShortMonthsAndUnsupportedYears() {
        assertFalse(conversion.validateSourceDate(new SourceDate(2023, 2, 29, null),
                CalendarSystem.GREGORIAN).valid());
        assertTrue(conversion.validateSourceDate(new SourceDate(2024, 2, 29, null),
                CalendarSystem.GREGORIAN).valid());
        assertTrue(conversion.validateSourceDate(new SourceDate(1445, 1, 29, null),
                CalendarSystem.HIJRI).valid());
        assertFalse(conversion.validateSourceDate(new SourceDate(1445, 1, 30, null),
                CalendarSystem.HIJRI).valid());
        assertFalse(conversion.validateSourceDate(new SourceDate(9999, 1, 1, null),
                CalendarSystem.HIJRI).valid());
        assertFalse(conversion.validateSourceDate(new SourceDate(9999, 1, 1, null),
                CalendarSystem.MALAYALAM).valid());
        assertFalse(conversion.validateSourceDate(new SourceDate(1202, 13, 1, null),
                CalendarSystem.MALAYALAM).errors().isEmpty());
    }

    @Test
    void malayalamMonthAndYearBoundaryRoundTrip() {
        GregorianDate first = conversion.toGregorian(new SourceDate(1202, 1, 1, null),
                CalendarSystem.MALAYALAM);
        SourceDate before = conversion.fromGregorian(new GregorianDate(first.date().minusDays(1), null),
                CalendarSystem.MALAYALAM);
        assertEquals(1201, before.getYear());
        assertEquals(12, before.getMonth());
        assertEquals(first.date().minusDays(1),
                conversion.toGregorian(before, CalendarSystem.MALAYALAM).date());
    }

    private void assertRoundTrip(CalendarSystem system, int year, int month, int day, LocalDate expected) {
        LocalTime time = LocalTime.of(9, 30);
        SourceDate original = new SourceDate(year, month, day, time);
        GregorianDate converted = conversion.toGregorian(original, system);
        assertEquals(expected, converted.date());
        assertEquals(time, converted.time());
        SourceDate restored = conversion.fromGregorian(converted, system);
        assertEquals(year, restored.getYear());
        assertEquals(month, restored.getMonth());
        assertEquals(day, restored.getDay());
        assertEquals(time, restored.getTime());
    }
}
