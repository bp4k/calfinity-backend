package net.bp4k.locationlens.service;

import net.bp4k.locationlens.calendar.GregorianConverter;
import net.bp4k.locationlens.calendar.HijriConverter;
import net.bp4k.locationlens.calendar.MalayalamConverter;

import static java.time.DayOfWeek.MONDAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.dto.RecurrencePreviewRequest;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * MC/DC (masking) tests of {@link RecurrenceService}. Decision labels RS1 to
 * RS23 match the comments in the class. Tests S1 to S5 are new; every other
 * pair is shown by an existing test in {@link RecurrenceServiceTest} (V1 to
 * V38). 2025-06-02 is a Monday.
 *
 * <pre>
 * RS1  A userId null, B blank            (T,-) V1  (F,T) V2  (F,F) V27
 * RS2  A request, B zone, C system,      each alone true: V4 to V8
 *      D start, E end null               all false: V27
 * RS3  system != GREGORIAN               T: V9         F: V27
 * RS4  invalid zone (catch)              T: V11        F: V27
 * RS5  allDay (time ternaries)           T: V28        F: V27
 * RS6  end before start                  T: V15        F: S1 (equal)
 * RS7  allDay (occurrence builder)       T: V29        F: V30
 * RS8  rule == null                      T: V27        F: V30
 * RS9  frequency == null                 T: V16        F: V30
 * RS10 interval &lt; 1                      T: V17        F: V30
 * RS11 A count != null, B count &lt; 1      (F,-) V36 (T,T) V18 (T,F) V30
 * RS12 A days != null, B !isEmpty        (F,-) V34 (T,T) V20 (T,F) S2
 * RS13 frequency == SELECTED_DAYS        T: V30        F: V34
 * RS14 A !hasDays, B !contains start     (T,-) V19a, S3 (null days)
 *                                        (F,T) V19b    (F,F) V30
 * RS15 hasDays (other frequencies)       T: V20        F: V34
 * RS16 A count null, B endDate null      (T,T) V21 (F,-) V30 (T,F) V36
 * RS17 endDate == null                   T: V30        F: V36
 * RS18 A until != null, B until &lt; start  (F,-) V30 (T,T) V22
 *                                        (T,F) V36, S4 (until == start)
 * RS19 A count != null, B count &gt; max    (F,-) V36 (T,T) V23 (T,F) V25
 * RS20 dates &gt; max (endDate rule)        T/F: S5
 * RS21 time == null                      T: V13        F: V27
 * RS22 invalid time (catch)              T: V14        F: V27
 * RS23 invalid date (catch)              T: V12        F: V27
 * </pre>
 */
class RecurrenceServiceMcdcTest {

    private static final String USER = "user";
    private static final String UTC = "UTC";

    private final RecurrenceService service = new RecurrenceService(500, new CalendarConversionService(java.util.List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter())));

    private static SourceDateDto at(int year, int month, int day, String time) {
        return new SourceDateDto(year, month, day, time);
    }

    private static SourceDateDto on(int year, int month, int day) {
        return new SourceDateDto(year, month, day, null);
    }

    private static RecurrenceRuleDto rule(RecurrenceFrequency frequency,
            Set<DayOfWeek> days, Integer count, SourceDateDto endDate) {
        return new RecurrenceRuleDto(frequency, 1, days, count, endDate);
    }

    /** Monday 2025-06-02, 10:00 to 11:00 UTC. */
    private static RecurrencePreviewRequest mondayAt10(RecurrenceRuleDto rule) {
        return new RecurrencePreviewRequest(false, UTC, CalendarSystem.GREGORIAN,
                at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:00"), rule);
    }

    private static void assertBadRequest(Runnable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call::run);
        assertEquals(400, exception.getStatusCode().value());
    }

    // S1, RS6 = F at the boundary: an end equal to the start is not before
    // it, so a zero-length event is allowed.
    @Test
    void zeroLengthEventIsAllowed() {
        List<EventOccurrenceResponse> occurrences = service.previewRecurrence(
                USER, new RecurrencePreviewRequest(false, UTC,
                        CalendarSystem.GREGORIAN, at(2025, 6, 2, "10:00"),
                        at(2025, 6, 2, "10:00"), null));
        assertEquals(1, occurrences.size());
        assertEquals(Instant.parse("2025-06-02T10:00:00Z"),
                occurrences.get(0).gregorianStart());
        assertEquals(Instant.parse("2025-06-02T10:00:00Z"),
                occurrences.get(0).gregorianEnd());
    }

    // S2, RS12 (T,F): an empty daysOfWeek is "no days", so WEEKLY accepts
    // it. Pairs with V20 (T,T), where {MONDAY} is rejected: only B changed.
    @Test
    void emptyDaysOfWeekIsAllowedForOtherFrequencies() {
        assertEquals(2, service.previewRecurrence(USER, mondayAt10(
                rule(RecurrenceFrequency.WEEKLY, Set.of(), 2, null))).size());
        assertBadRequest(() -> service.previewRecurrence(USER, mondayAt10(
                rule(RecurrenceFrequency.WEEKLY, Set.of(MONDAY), 2, null))));
    }

    // S3, RS14 A = T through RS12 A = F: SELECTED_DAYS with null days.
    @Test
    void selectedDaysWithNullDaysIsBadRequest() {
        assertBadRequest(() -> service.previewRecurrence(USER, mondayAt10(
                rule(RecurrenceFrequency.SELECTED_DAYS, null, 2, null))));
    }

    // S4, RS18 (T,F) at the boundary: an endDate equal to the start is not
    // before it, and gives just the first occurrence.
    @Test
    void endDateOnTheStartGivesOneOccurrence() {
        List<EventOccurrenceResponse> occurrences = service.previewRecurrence(
                USER, mondayAt10(rule(RecurrenceFrequency.DAILY, null, null,
                        on(2025, 6, 2))));
        assertEquals(1, occurrences.size());
        assertEquals(at(2025, 6, 2, "10:00"), occurrences.get(0).sourceDate());
    }

    // S5, RS20 F then T: with a maximum of 3, an endDate rule giving exactly
    // 3 occurrences passes, and one giving 4 is rejected. Only the endDate
    // changed. (A count rule cannot reach RS20 = T; RS19 rejects it first.)
    @Test
    void endDateRuleIsCheckedAgainstTheMaximum() {
        RecurrenceService small = new RecurrenceService(3, new CalendarConversionService(java.util.List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter())));
        assertEquals(3, small.previewRecurrence(USER, mondayAt10(
                rule(RecurrenceFrequency.DAILY, null, null, on(2025, 6, 4))))
                .size());
        assertBadRequest(() -> small.previewRecurrence(USER, mondayAt10(
                rule(RecurrenceFrequency.DAILY, null, null, on(2025, 6, 5)))));
    }
}
