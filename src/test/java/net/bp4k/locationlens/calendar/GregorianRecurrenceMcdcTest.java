package net.bp4k.locationlens.calendar;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * MC/DC (masking) tests of {@link GregorianRecurrence}. Decision labels
 * GD1 to GD18 match the comments in the class. Tests M1 to M3 are new; every
 * other pair is shown by an existing test in {@link GregorianRecurrenceTest}
 * (R1 to R18; "R18#n" is the n-th call in that test's list).
 * 2025-06-02 is a Monday.
 *
 * <pre>
 * GD1  count == null                     T: R13        F: R1
 * GD2  switch (frequency)                DAILY R1, WEEKLY R3,
 *                                        SELECTED_DAYS R5, MONTHLY R8
 * GD3  A size &lt; max, B !afterUntil      (T,T) R1 loop  (F,-) R1 end
 *                                        (T,F) R13 end
 * GD4  date before start                 T: R6         F: R5
 * GD5  afterUntil (selectedDays)         T: M1         F: R5
 * GD6  size &gt;= max (selectedDays)        T/F: R5
 * GD7  1st of month after until          T: R17        F: R8
 * GD8  month lacks the day               T/F: R9
 * GD9  afterUntil (monthly occurrence)   T: M2         F: R8
 * GD10 size &gt;= max (monthly)             T/F: R8
 * GD11 A until != null, B isAfter        (F,-) R1  (T,F)/(T,T) R13
 * GD12 A start null, B frequency null    (T,-) R18#7 (F,T) R18#8 (F,F) R1
 * GD13 interval &lt; 1                      T: R18#0      F: R1
 * GD14 A count != null, B count &lt; 1      (F,-) R13 (T,T) R18#1 (T,F) R1
 * GD15 A count null, B until null        (T,T) R18#2 (F,-) R1 (T,F) R13
 * GD16 A until != null, B until &lt; start  (F,-) R1 (T,T) R18#6 (T,F) R13
 * GD17 limit &lt; 1                         T: R18#9      F: R16
 * GD18 A SELECTED, B days null,          A: M3 (F) vs R18#5 (T)
 *      C empty, D !contains              B: R18#4  C: R18#3
 *                                        D: R18#5 (T) vs R5 (F)
 * </pre>
 */
class GregorianRecurrenceMcdcTest {

    private static final int NO_CAP = 1000;

    private static LocalDate d(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    // M1, GD5 = T: a SELECTED_DAYS rule ends at until. Wednesday 06-11 is
    // the first selected day after until (06-10), so generation stops there.
    @Test
    void selectedDaysStopsAtUntil() {
        assertEquals(List.of(d(2025, 6, 2), d(2025, 6, 4), d(2025, 6, 9)),
                GregorianRecurrence.dates(d(2025, 6, 2),
                        RecurrenceFrequency.SELECTED_DAYS, 1,
                        Set.of(MONDAY, WEDNESDAY), null, d(2025, 6, 10),
                        NO_CAP));
    }

    // M2, GD7 = F then GD9 = T: February starts before until (02-10), but
    // its occurrence (02-15) is after it.
    @Test
    void monthlyStopsWhenTheOccurrenceIsAfterUntil() {
        assertEquals(List.of(d(2025, 1, 15)),
                GregorianRecurrence.dates(d(2025, 1, 15),
                        RecurrenceFrequency.MONTHLY, 1, null, null,
                        d(2025, 2, 10), NO_CAP));
    }

    // M3, GD18 A = F (B, C = F, D = T): the same days as R18#5 ({WEDNESDAY}
    // from a Monday), which throws for SELECTED_DAYS, are accepted and
    // ignored for DAILY. Only A changed, and the outcome changed.
    @Test
    void daysOfWeekAreIgnoredForOtherFrequencies() {
        assertEquals(List.of(d(2025, 6, 2), d(2025, 6, 3)),
                GregorianRecurrence.dates(d(2025, 6, 2),
                        RecurrenceFrequency.DAILY, 1, Set.of(WEDNESDAY), 2,
                        null, NO_CAP));
        // The R18#5 side of the pair, repeated here so the pair is visible.
        assertThrows(IllegalArgumentException.class,
                () -> GregorianRecurrence.dates(d(2025, 6, 2),
                        RecurrenceFrequency.SELECTED_DAYS, 1,
                        Set.of(WEDNESDAY), 2, null, NO_CAP));
    }
}
