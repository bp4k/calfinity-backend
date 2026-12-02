package net.bp4k.locationlens.service;

import net.bp4k.locationlens.calendar.GregorianConverter;
import net.bp4k.locationlens.calendar.HijriConverter;
import net.bp4k.locationlens.calendar.MalayalamConverter;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.dto.RecurrencePreviewRequest;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * Black-box tests of {@link RecurrenceService#previewRecurrence}. The
 * service needs no Spring context or database, so it is built directly.
 * Test IDs V1 to V38 match the approved plan. 2025-06-02 is a Monday.
 */
class RecurrenceServiceTest {

    private static final String USER = "user";
    private static final String UTC = "UTC";

    private final RecurrenceService service = new RecurrenceService(500, new CalendarConversionService(java.util.List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter())));

    // ---- request builders ----

    private static SourceDateDto at(int year, int month, int day, String time) {
        return new SourceDateDto(year, month, day, time);
    }

    private static SourceDateDto on(int year, int month, int day) {
        return new SourceDateDto(year, month, day, null);
    }

    private static RecurrencePreviewRequest timed(String zone,
            SourceDateDto start, SourceDateDto end, RecurrenceRuleDto rule) {
        return new RecurrencePreviewRequest(false, zone,
                CalendarSystem.GREGORIAN, start, end, rule);
    }

    private static RecurrencePreviewRequest allDay(String zone,
            SourceDateDto start, SourceDateDto end, RecurrenceRuleDto rule) {
        return new RecurrencePreviewRequest(true, zone,
                CalendarSystem.GREGORIAN, start, end, rule);
    }

    private static RecurrenceRuleDto rule(RecurrenceFrequency frequency,
            int interval, Set<DayOfWeek> days, Integer count,
            SourceDateDto endDate) {
        return new RecurrenceRuleDto(frequency, interval, days, count, endDate);
    }

    private static RecurrenceRuleDto dailyCount(int count) {
        return rule(RecurrenceFrequency.DAILY, 1, null, count, null);
    }

    /** A valid timed request: Monday 2025-06-02, 10:00 to 11:00 UTC. */
    private static RecurrencePreviewRequest valid(RecurrenceRuleDto rule) {
        return timed(UTC, at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:00"), rule);
    }

    private List<EventOccurrenceResponse> preview(RecurrencePreviewRequest request) {
        return service.previewRecurrence(USER, request);
    }

    private static ResponseStatusException assertStatus(
            int expected, Executable call) {
        ResponseStatusException exception =
                assertThrows(ResponseStatusException.class, call);
        assertEquals(expected, exception.getStatusCode().value());
        return exception;
    }

    private void assertBadRequest(RecurrencePreviewRequest request) {
        assertStatus(400, () -> preview(request));
    }

    // ---- errors ----

    // V1
    @Test
    void nullUserIsUnauthorized() {
        assertStatus(401, () -> service.previewRecurrence(null, valid(dailyCount(2))));
    }

    // V2
    @Test
    void blankUserIsUnauthorized() {
        assertStatus(401, () -> service.previewRecurrence("  ", valid(dailyCount(2))));
    }

    // V3
    @Test
    void unauthorizedTakesPrecedenceOverMissingRequest() {
        assertStatus(401, () -> service.previewRecurrence(" ", null));
    }

    // V4 to V8
    @Test
    void missingRequiredFieldsAreBadRequest() {
        assertStatus(400, () -> preview(null));
        assertBadRequest(timed(null, at(2025, 6, 2, "10:00"),
                at(2025, 6, 2, "11:00"), null));
        assertBadRequest(new RecurrencePreviewRequest(false, UTC, null,
                at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:00"), null));
        assertBadRequest(timed(UTC, null, at(2025, 6, 2, "11:00"), null));
        assertBadRequest(timed(UTC, at(2025, 6, 2, "10:00"), null, null));
    }

    // V9, V10
    @Test
    void sourceCalendarsUseTheirOwnDates() {
        var hijri = preview(new RecurrencePreviewRequest(true, UTC, CalendarSystem.HIJRI,
                on(1445, 9, 1), on(1445, 9, 2), null));
        assertEquals(Instant.parse("2024-03-11T00:00:00Z"), hijri.getFirst().gregorianStart());
        var malayalam = preview(new RecurrencePreviewRequest(true, UTC, CalendarSystem.MALAYALAM,
                on(1202, 1, 1), on(1202, 1, 2), null));
        assertEquals(CalendarSystem.MALAYALAM, malayalam.getFirst().sourceSystem());
    }

    // V11
    @Test
    void unknownTimeZoneIsBadRequest() {
        assertBadRequest(timed("Mars/Base", at(2025, 6, 2, "10:00"),
                at(2025, 6, 2, "11:00"), null));
    }

    // V12
    @Test
    void impossibleDatesAreBadRequest() {
        assertBadRequest(timed(UTC, at(2025, 2, 30, "10:00"),
                at(2025, 3, 1, "11:00"), null));
        assertBadRequest(timed(UTC, at(2025, 2, 2, "10:00"),
                at(2025, 2, 30, "11:00"), null));
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 1, null, null,
                on(2025, 2, 30))));
    }

    // V13
    @Test
    void timedEventWithoutTimeIsBadRequest() {
        assertBadRequest(timed(UTC, on(2025, 6, 2), at(2025, 6, 2, "11:00"), null));
    }

    // V14
    @Test
    void invalidTimesAreBadRequest() {
        assertBadRequest(timed(UTC, at(2025, 6, 2, "25:00"),
                at(2025, 6, 2, "26:00"), null));
        assertBadRequest(timed(UTC, at(2025, 6, 2, "9am"),
                at(2025, 6, 2, "11:00"), null));
    }

    // V15
    @Test
    void endBeforeStartIsBadRequest() {
        assertBadRequest(timed(UTC, at(2025, 6, 2, "10:00"),
                at(2025, 6, 2, "09:00"), null));
        assertBadRequest(allDay(UTC, on(2025, 6, 3), on(2025, 6, 2), null));
    }

    // V16 to V18
    @Test
    void invalidRuleNumbersAreBadRequest() {
        assertBadRequest(valid(rule(null, 1, null, 3, null)));
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 0, null, 3, null)));
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 1, null, 0, null)));
    }

    // V19
    @Test
    void selectedDaysNeedsDaysIncludingTheStart() {
        assertBadRequest(valid(rule(RecurrenceFrequency.SELECTED_DAYS, 1,
                Set.of(), 3, null)));
        assertBadRequest(valid(rule(RecurrenceFrequency.SELECTED_DAYS, 1,
                Set.of(WEDNESDAY), 3, null)));
    }

    // V20
    @Test
    void daysOfWeekWithOtherFrequencyIsBadRequest() {
        assertBadRequest(valid(rule(RecurrenceFrequency.WEEKLY, 1,
                Set.of(MONDAY), 3, null)));
    }

    // V21
    @Test
    void unboundedRuleIsBadRequest() {
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 1, null, null, null)));
    }

    // V22
    @Test
    void endDateBeforeStartIsBadRequest() {
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 1, null, null,
                on(2025, 6, 1))));
    }

    // V23
    @Test
    void countAboveMaximumIsBadRequest() {
        ResponseStatusException exception =
                assertStatus(400, () -> preview(valid(dailyCount(501))));
        assertTrue(exception.getReason().contains("500"), exception.getReason());
    }

    // V24
    @Test
    void dateRangeAboveMaximumIsBadRequest() {
        assertBadRequest(valid(rule(RecurrenceFrequency.DAILY, 1, null, null,
                on(2027, 6, 2))));
    }

    // V25
    @Test
    void exactlyTheMaximumIsAllowed() {
        assertEquals(500, preview(valid(dailyCount(500))).size());
    }

    // V26
    @Test
    void maximumIsConfigurable() {
        RecurrenceService small = new RecurrenceService(3, new CalendarConversionService(java.util.List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter())));
        assertEquals(3, small.previewRecurrence(USER, valid(dailyCount(3))).size());
        assertStatus(400, () -> small.previewRecurrence(USER, valid(dailyCount(4))));
    }

    // ---- successful previews ----

    // V27
    @Test
    void singleTimedOccurrence() {
        List<EventOccurrenceResponse> occurrences = preview(timed("Asia/Kolkata",
                at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:00"), null));
        assertEquals(1, occurrences.size());
        EventOccurrenceResponse only = occurrences.get(0);
        assertEquals(Instant.parse("2025-06-02T04:30:00Z"), only.gregorianStart());
        assertEquals(Instant.parse("2025-06-02T05:30:00Z"), only.gregorianEnd());
        assertNull(only.eventId());
        assertNull(only.calendarId());
        assertNull(only.title());
        assertNull(only.description());
        assertNull(only.location());
        assertFalse(only.allDay());
        assertEquals(CalendarSystem.GREGORIAN, only.sourceSystem());
        assertEquals(at(2025, 6, 2, "10:00"), only.sourceDate());
    }

    // V28
    @Test
    void singleAllDayOccurrenceUsesFloatingDatesAndExclusiveEnd() {
        EventOccurrenceResponse only = preview(allDay("Asia/Kolkata",
                on(2025, 6, 2), on(2025, 6, 2), null)).get(0);
        assertEquals(Instant.parse("2025-06-02T00:00:00Z"), only.gregorianStart());
        assertEquals(Instant.parse("2025-06-03T00:00:00Z"), only.gregorianEnd());
        assertTrue(only.allDay());
    }

    // V29
    @Test
    void multiDayAllDayOccurrencesKeepTheirSpan() {
        List<EventOccurrenceResponse> occurrences = preview(allDay(UTC,
                on(2025, 3, 1), on(2025, 3, 3),
                rule(RecurrenceFrequency.WEEKLY, 1, null, 3, null)));
        assertEquals(List.of(Instant.parse("2025-03-01T00:00:00Z"),
                        Instant.parse("2025-03-08T00:00:00Z"),
                        Instant.parse("2025-03-15T00:00:00Z")),
                occurrences.stream().map(EventOccurrenceResponse::gregorianStart).toList());
        assertEquals(List.of(Instant.parse("2025-03-03T00:00:00Z"),
                        Instant.parse("2025-03-10T00:00:00Z"),
                        Instant.parse("2025-03-17T00:00:00Z")),
                occurrences.stream().map(EventOccurrenceResponse::gregorianEnd).toList());
    }

    // V30
    @Test
    void timedOccurrencesKeepTheFirstOccurrencesLength() {
        List<EventOccurrenceResponse> occurrences = preview(timed(UTC,
                at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:30"),
                rule(RecurrenceFrequency.SELECTED_DAYS, 1,
                        Set.of(MONDAY, WEDNESDAY), 3, null)));
        assertEquals(3, occurrences.size());
        for (EventOccurrenceResponse occurrence : occurrences) {
            assertEquals(Duration.ofMinutes(90), Duration.between(
                    occurrence.gregorianStart(), occurrence.gregorianEnd()));
        }
    }

    // V31
    @Test
    void overnightOccurrencesEndTheNextDay() {
        List<EventOccurrenceResponse> occurrences = preview(timed(UTC,
                at(2025, 6, 1, "22:00"), at(2025, 6, 2, "01:00"), dailyCount(2)));
        assertEquals(List.of(Instant.parse("2025-06-02T01:00:00Z"),
                        Instant.parse("2025-06-03T01:00:00Z")),
                occurrences.stream().map(EventOccurrenceResponse::gregorianEnd).toList());
    }

    // V32
    @Test
    void localTimeIsKeptAcrossDaylightSaving() {
        List<EventOccurrenceResponse> occurrences = preview(timed(
                "America/New_York", at(2025, 3, 8, "09:00"),
                at(2025, 3, 8, "10:00"), dailyCount(3)));
        assertEquals(List.of(Instant.parse("2025-03-08T14:00:00Z"),
                        Instant.parse("2025-03-09T13:00:00Z"),
                        Instant.parse("2025-03-10T13:00:00Z")),
                occurrences.stream().map(EventOccurrenceResponse::gregorianStart).toList());
    }

    // V33
    @Test
    void nonexistentLocalTimeMovesBothEndpointsForward() {
        EventOccurrenceResponse only = preview(timed("America/New_York",
                at(2025, 3, 9, "02:30"), at(2025, 3, 9, "04:00"), null)).get(0);
        assertEquals(Instant.parse("2025-03-09T07:30:00Z"), only.gregorianStart());
        // Keep the requested 90-minute local duration after moving the start out of the gap.
        assertEquals(Instant.parse("2025-03-09T09:00:00Z"), only.gregorianEnd());
    }

    // V34
    @Test
    void sourceDateIsEachOccurrencesStart() {
        List<EventOccurrenceResponse> timedOccurrences = preview(valid(
                rule(RecurrenceFrequency.WEEKLY, 1, null, 2, null)));
        assertEquals(List.of(at(2025, 6, 2, "10:00"), at(2025, 6, 9, "10:00")),
                timedOccurrences.stream().map(EventOccurrenceResponse::sourceDate).toList());

        List<EventOccurrenceResponse> allDayOccurrences = preview(allDay(UTC,
                on(2025, 6, 2), on(2025, 6, 2), dailyCount(2)));
        assertEquals(List.of(on(2025, 6, 2), on(2025, 6, 3)),
                allDayOccurrences.stream().map(EventOccurrenceResponse::sourceDate).toList());
    }

    // V35
    @Test
    void allDayIgnoresTimes() {
        EventOccurrenceResponse only = preview(allDay(UTC,
                at(2025, 6, 2, "15:00"), at(2025, 6, 2, "nonsense"), null)).get(0);
        assertEquals(Instant.parse("2025-06-02T00:00:00Z"), only.gregorianStart());
        assertEquals(Instant.parse("2025-06-03T00:00:00Z"), only.gregorianEnd());
        assertNull(only.sourceDate().time());
    }

    // V36
    @Test
    void endDateTimeIsIgnored() {
        assertEquals(3, preview(valid(rule(RecurrenceFrequency.DAILY, 1, null,
                null, at(2025, 6, 4, "00:00")))).size());
    }

    // V37
    @Test
    void secondsAreAccepted() {
        EventOccurrenceResponse only = preview(timed(UTC,
                at(2025, 6, 2, "10:00:30"), at(2025, 6, 2, "11:00"), null)).get(0);
        assertEquals(Instant.parse("2025-06-02T10:00:30Z"), only.gregorianStart());
    }

    // V38
    @Test
    void monthlySkipsMonthsWithoutTheDay() {
        List<EventOccurrenceResponse> occurrences = preview(timed(UTC,
                at(2025, 1, 31, "10:00"), at(2025, 1, 31, "11:00"),
                rule(RecurrenceFrequency.MONTHLY, 1, null, null, on(2025, 6, 30))));
        assertEquals(List.of(at(2025, 1, 31, "10:00"), at(2025, 3, 31, "10:00"),
                        at(2025, 5, 31, "10:00")),
                occurrences.stream().map(EventOccurrenceResponse::sourceDate).toList());
    }

    @Test
    void rejectsNullSelectedWeekdays() {
        var days = new java.util.HashSet<java.time.DayOfWeek>();
        days.add(java.time.DayOfWeek.MONDAY);
        days.add(null);
        assertBadRequest(timed(UTC, at(2025, 6, 2, "10:00"), at(2025, 6, 2, "11:00"),
                rule(RecurrenceFrequency.SELECTED_DAYS, 1, days, 2, null)));
    }
}
