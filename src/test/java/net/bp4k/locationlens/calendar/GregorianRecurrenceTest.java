package net.bp4k.locationlens.calendar;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * Tests of {@link GregorianRecurrence#dates}. Test IDs R1 to R18 match the
 * approved plan. 2025-06-02 is a Monday.
 */
class GregorianRecurrenceTest {

    private static final int NO_CAP = 1000;

    private static LocalDate d(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    private static List<LocalDate> byCount(LocalDate start,
            RecurrenceFrequency frequency, int interval, int count) {
        return GregorianRecurrence.dates(
                start, frequency, interval, null, count, null, NO_CAP);
    }

    private static List<LocalDate> selected(LocalDate start, int interval,
            Set<DayOfWeek> days, int count) {
        return GregorianRecurrence.dates(start,
                RecurrenceFrequency.SELECTED_DAYS, interval, days, count,
                null, NO_CAP);
    }

    // R1
    @Test
    void dailyEveryDay() {
        assertEquals(List.of(d(2025, 6, 1), d(2025, 6, 2), d(2025, 6, 3)),
                byCount(d(2025, 6, 1), RecurrenceFrequency.DAILY, 1, 3));
    }

    // R2
    @Test
    void dailyEveryOtherDay() {
        assertEquals(List.of(d(2025, 6, 1), d(2025, 6, 3), d(2025, 6, 5)),
                byCount(d(2025, 6, 1), RecurrenceFrequency.DAILY, 2, 3));
    }

    // R3
    @Test
    void weeklyOnStartWeekday() {
        assertEquals(List.of(d(2025, 6, 4), d(2025, 6, 11), d(2025, 6, 18)),
                byCount(d(2025, 6, 4), RecurrenceFrequency.WEEKLY, 1, 3));
    }

    // R4
    @Test
    void weeklyEverySecondWeek() {
        assertEquals(List.of(d(2025, 6, 4), d(2025, 6, 18), d(2025, 7, 2)),
                byCount(d(2025, 6, 4), RecurrenceFrequency.WEEKLY, 2, 3));
    }

    // R5
    @Test
    void selectedDaysFromMonday() {
        assertEquals(List.of(d(2025, 6, 2), d(2025, 6, 4), d(2025, 6, 6),
                        d(2025, 6, 9), d(2025, 6, 11)),
                selected(d(2025, 6, 2), 1, Set.of(MONDAY, WEDNESDAY, FRIDAY), 5));
    }

    // R6: the Monday before the start is not included.
    @Test
    void selectedDaysStartingMidWeek() {
        assertEquals(List.of(d(2025, 6, 4), d(2025, 6, 9), d(2025, 6, 11)),
                selected(d(2025, 6, 4), 1, Set.of(MONDAY, WEDNESDAY), 3));
    }

    // R7
    @Test
    void selectedDaysEverySecondWeek() {
        assertEquals(List.of(d(2025, 6, 2), d(2025, 6, 4), d(2025, 6, 16),
                        d(2025, 6, 18)),
                selected(d(2025, 6, 2), 2, Set.of(MONDAY, WEDNESDAY), 4));
    }

    // R8
    @Test
    void monthlyOnTheFifteenth() {
        assertEquals(List.of(d(2025, 1, 15), d(2025, 2, 15), d(2025, 3, 15)),
                byCount(d(2025, 1, 15), RecurrenceFrequency.MONTHLY, 1, 3));
    }

    // R9: months without a 31st are skipped and do not count.
    @Test
    void monthlyOnThe31stSkipsShortMonths() {
        assertEquals(List.of(d(2025, 1, 31), d(2025, 3, 31), d(2025, 5, 31)),
                byCount(d(2025, 1, 31), RecurrenceFrequency.MONTHLY, 1, 3));
    }

    // R10
    @Test
    void monthlyOnThe29thDependsOnLeapYear() {
        assertEquals(List.of(d(2024, 1, 29), d(2024, 2, 29)),
                byCount(d(2024, 1, 29), RecurrenceFrequency.MONTHLY, 1, 2));
        assertEquals(List.of(d(2025, 1, 29), d(2025, 3, 29)),
                byCount(d(2025, 1, 29), RecurrenceFrequency.MONTHLY, 1, 2));
    }

    // R11
    @Test
    void monthlyEverySecondMonth() {
        assertEquals(List.of(d(2025, 1, 15), d(2025, 3, 15), d(2025, 5, 15)),
                byCount(d(2025, 1, 15), RecurrenceFrequency.MONTHLY, 2, 3));
    }

    // R12
    @Test
    void crossesTheYearBoundary() {
        assertEquals(List.of(d(2024, 12, 30), d(2024, 12, 31), d(2025, 1, 1)),
                byCount(d(2024, 12, 30), RecurrenceFrequency.DAILY, 1, 3));
        assertEquals(List.of(d(2024, 12, 10), d(2025, 1, 10)),
                byCount(d(2024, 12, 10), RecurrenceFrequency.MONTHLY, 1, 2));
    }

    // R13
    @Test
    void untilIsInclusive() {
        assertEquals(List.of(d(2025, 6, 1), d(2025, 6, 2), d(2025, 6, 3)),
                GregorianRecurrence.dates(d(2025, 6, 1),
                        RecurrenceFrequency.DAILY, 1, null, null,
                        d(2025, 6, 3), NO_CAP));
        assertEquals(List.of(d(2025, 6, 1)),
                GregorianRecurrence.dates(d(2025, 6, 1),
                        RecurrenceFrequency.DAILY, 1, null, null,
                        d(2025, 6, 1), NO_CAP));
    }

    // R14
    @Test
    void countAndUntilStopAtWhicheverComesFirst() {
        assertEquals(List.of(d(2025, 6, 1), d(2025, 6, 2)),
                GregorianRecurrence.dates(d(2025, 6, 1),
                        RecurrenceFrequency.DAILY, 1, null, 2,
                        d(2025, 12, 31), NO_CAP));
        assertEquals(List.of(d(2025, 6, 1), d(2025, 6, 2), d(2025, 6, 3)),
                GregorianRecurrence.dates(d(2025, 6, 1),
                        RecurrenceFrequency.DAILY, 1, null, 10,
                        d(2025, 6, 3), NO_CAP));
    }

    // R15
    @Test
    void countOneIsJustTheStart() {
        assertEquals(List.of(d(2025, 6, 4)),
                byCount(d(2025, 6, 4), RecurrenceFrequency.WEEKLY, 1, 1));
    }

    // R16
    @Test
    void limitCapsTheResult() {
        assertEquals(5, GregorianRecurrence.dates(d(2025, 6, 1),
                RecurrenceFrequency.DAILY, 1, null, null, d(2030, 1, 1), 5)
                .size());
    }

    // R17
    @Test
    void monthlyUntilInsideASkippedMonth() {
        assertEquals(List.of(d(2025, 1, 31), d(2025, 3, 31)),
                GregorianRecurrence.dates(d(2025, 1, 31),
                        RecurrenceFrequency.MONTHLY, 1, null, null,
                        d(2025, 4, 30), NO_CAP));
    }

    // R18
    @Test
    void invalidArgumentsAreRejected() {
        LocalDate monday = d(2025, 6, 2);
        RecurrenceFrequency daily = RecurrenceFrequency.DAILY;
        RecurrenceFrequency selectedDays = RecurrenceFrequency.SELECTED_DAYS;
        List<Runnable> calls = List.of(
                () -> GregorianRecurrence.dates(monday, daily, 0, null, 3, null, 10),
                () -> GregorianRecurrence.dates(monday, daily, 1, null, 0, null, 10),
                () -> GregorianRecurrence.dates(monday, daily, 1, null, null, null, 10),
                () -> GregorianRecurrence.dates(monday, selectedDays, 1, Set.of(), 3, null, 10),
                () -> GregorianRecurrence.dates(monday, selectedDays, 1, null, 3, null, 10),
                () -> GregorianRecurrence.dates(monday, selectedDays, 1,
                        Set.of(WEDNESDAY), 3, null, 10),
                () -> GregorianRecurrence.dates(monday, daily, 1, null, null,
                        d(2025, 6, 1), 10),
                () -> GregorianRecurrence.dates(null, daily, 1, null, 3, null, 10),
                () -> GregorianRecurrence.dates(monday, null, 1, null, 3, null, 10),
                () -> GregorianRecurrence.dates(monday, daily, 1, null, 3, null, 0));
        for (int i = 0; i < calls.size(); i++) {
            Runnable call = calls.get(i);
            assertThrows(IllegalArgumentException.class, call::run,
                    "invalid case " + i);
        }
    }
}
