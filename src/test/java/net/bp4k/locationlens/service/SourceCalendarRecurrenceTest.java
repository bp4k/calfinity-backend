package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.server.ResponseStatusException;
import net.bp4k.locationlens.calendar.*;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.*;

class SourceCalendarRecurrenceTest {
    final CalendarConversionService conversion = new CalendarConversionService(List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter()));
    final RecurrenceService service = new RecurrenceService(500, conversion);
    SourceDateDto start(CalendarSystem system) { return system == CalendarSystem.HIJRI ? new SourceDateDto(1445, 9, 1, null) : new SourceDateDto(1202, 1, 1, null); }
    LocalDate gregorian(SourceDateDto date, CalendarSystem system) { return conversion.toGregorian(new SourceDate(date.year(), date.month(), date.day(), null), system).date(); }
    List<EventOccurrenceResponse> preview(CalendarSystem system, SourceDateDto start, SourceDateDto end, RecurrenceRuleDto rule) {
        return service.previewRecurrence("owner", new RecurrencePreviewRequest(true, "UTC", system, start, end, rule));
    }
    @ParameterizedTest @EnumSource(value=CalendarSystem.class, names={"HIJRI", "MALAYALAM"})
    void monthlyCountAndInclusiveSourceUntilUseSourceMonths(CalendarSystem system) {
        var first = start(system);
        var until = new SourceDateDto(first.year(), first.month() + 2, first.day(), null);
        var rule = new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, 10, until);
        var result = preview(system, first, first, rule);
        assertEquals(3, result.size());
        for (int i=0; i<3; i++) {
            var expected = new SourceDateDto(first.year(), first.month() + i, first.day(), null);
            assertEquals(expected, result.get(i).sourceDate());
            assertEquals(system, result.get(i).sourceSystem());
            assertEquals(gregorian(expected, system).atStartOfDay(ZoneOffset.UTC).toInstant(), result.get(i).gregorianStart());
            assertEquals(Duration.ofDays(1), Duration.between(result.get(i).gregorianStart(), result.get(i).gregorianEnd()));
        }
        assertEquals(2, preview(system, first, first, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 2, null, 2, until)).size());
    }
    @Test void hijriDay30SkipsShortMonthsWithoutDrifting() {
        HijrahDate first = HijrahDate.of(1445, 1, 1);
        while (first.lengthOfMonth() != 30) first = first.plus(1, java.time.temporal.ChronoUnit.MONTHS);
        var day = new SourceDateDto(first.get(ChronoField.YEAR_OF_ERA), first.get(ChronoField.MONTH_OF_YEAR), 30, null);
        var result = preview(CalendarSystem.HIJRI, day, day, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, 12, null));
        assertEquals(12, result.size());
        HijrahDate cursor = first;
        for (var occurrence : result) {
            while (cursor.lengthOfMonth() != 30) cursor = cursor.plus(1, java.time.temporal.ChronoUnit.MONTHS);
            assertEquals(LocalDate.from(cursor.with(ChronoField.DAY_OF_MONTH, 30)).atStartOfDay(ZoneOffset.UTC).toInstant(), occurrence.gregorianStart());
            assertEquals(30, occurrence.sourceDate().day());
            cursor = cursor.plus(1, java.time.temporal.ChronoUnit.MONTHS);
        }
    }
    @Test void malayalamDay32AndKollamYearRollover() {
        var first = new SourceDateDto(1201, 12, 32, null);
        var result = preview(CalendarSystem.MALAYALAM, first, first, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, 3, null));
        assertEquals(3, result.size());
        assertEquals(Instant.parse("2026-08-17T00:00:00Z"), result.getFirst().gregorianStart());
        assertTrue(result.get(1).sourceDate().year() >= 1202);
        for (var item : result) { assertEquals(32, item.sourceDate().day()); assertEquals(gregorian(item.sourceDate(), CalendarSystem.MALAYALAM).atStartOfDay(ZoneOffset.UTC).toInstant(), item.gregorianStart()); }
        var daily = preview(CalendarSystem.MALAYALAM, first, first, new RecurrenceRuleDto(RecurrenceFrequency.DAILY, 1, null, 2, null));
        assertEquals(new SourceDateDto(1202, 1, 1, null), daily.get(1).sourceDate());
    }
    @ParameterizedTest @EnumSource(value=CalendarSystem.class, names={"HIJRI", "MALAYALAM"})
    void fixedDayAndWeekRulesUseActualWeekdays(CalendarSystem system) {
        var first = start(system); var date = gregorian(first, system);
        for (var frequency : List.of(RecurrenceFrequency.DAILY, RecurrenceFrequency.WEEKLY, RecurrenceFrequency.SELECTED_DAYS)) {
            var rule = new RecurrenceRuleDto(frequency, 2, frequency == RecurrenceFrequency.SELECTED_DAYS ? Set.of(date.getDayOfWeek()) : null, 3, null);
            var result = preview(system, first, first, rule);
            assertEquals(3, result.size());
            assertEquals(date.plusDays(frequency == RecurrenceFrequency.DAILY ? 2 : 14).atStartOfDay(ZoneOffset.UTC).toInstant(), result.get(1).gregorianStart());
        }
        assertThrows(ResponseStatusException.class, () -> preview(system, first, first, new RecurrenceRuleDto(RecurrenceFrequency.SELECTED_DAYS, 1, Set.of(date.getDayOfWeek().plus(1)), 2, null)));
        assertThrows(ResponseStatusException.class, () -> preview(system, first, first, new RecurrenceRuleDto(RecurrenceFrequency.DAILY, 1, null, 501, null)));
        assertThrows(ResponseStatusException.class, () -> preview(system, first, first, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 0, null, 2, null)));
        assertThrows(ResponseStatusException.class, () -> preview(system, first, first, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, 2, new SourceDateDto(first.year()-1, first.month(), first.day(), null))));
    }
    @Test void timedHijriUsesLocalClockDurationAcrossDst() {
        var from = new SourceDateDto(1445, 8, 28, "09:00");
        var to = new SourceDateDto(1445, 8, 28, "10:00");
        var result = service.previewRecurrence("owner", new RecurrencePreviewRequest(false, "America/New_York", CalendarSystem.HIJRI, from, to, new RecurrenceRuleDto(RecurrenceFrequency.DAILY, 1, null, 3, null)));
        assertEquals(Instant.parse("2024-03-09T14:00:00Z"), result.getFirst().gregorianStart());
        assertEquals(Instant.parse("2024-03-10T13:00:00Z"), result.get(1).gregorianStart());
        assertEquals(Duration.ofHours(1), Duration.between(result.get(1).gregorianStart(), result.get(1).gregorianEnd()));
    }
    @Test void unsupportedVariantRangeIsA400NotAnUnboundedLoop() {
        var last = new SourceDateDto(1600, 12, 1, null);
        var ex = assertThrows(ResponseStatusException.class, () -> preview(CalendarSystem.HIJRI, last, last, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, 2, null)));
        assertEquals(400, ex.getStatusCode().value());
        assertEquals(1, preview(CalendarSystem.HIJRI, last, last, new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY, 1, null, null, last)).size());
    }

    @Test void previewKeepsSourceClockMicroseconds() {
        var date = new SourceDateDto(1445,9,1,"09:00:00.123456");
        var result = service.previewRecurrence("owner",new RecurrencePreviewRequest(false,"UTC",CalendarSystem.HIJRI,date,date,
                new RecurrenceRuleDto(RecurrenceFrequency.DAILY,1,null,2,null)));
        assertEquals(Instant.parse("2024-03-11T09:00:00.123456Z"),result.getFirst().gregorianStart());
    }

    @Test void gregorianCompatibilityEntryPointRetainsDefaultCalendar() {
        assertEquals(List.of(LocalDate.of(2026,1,31),LocalDate.of(2026,3,31)), service.expandDates(
                LocalDate.of(2026,1,31),new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY,1,null,2,null)));
    }
    @Test void inclusiveUntilBeforeTheNextMonthlyCandidateStopsWithoutIncludingIt() {
        var first=new SourceDateDto(1445,9,15,null);
        var until=new SourceDateDto(1445,10,10,null);
        assertEquals(1, preview(CalendarSystem.HIJRI,first,first,
                new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY,1,null,null,until)).size());
        var small=new RecurrenceService(2,conversion);
        assertThrows(ResponseStatusException.class, () -> small.previewRecurrence("owner",
                new RecurrencePreviewRequest(true,"UTC",CalendarSystem.HIJRI,first,first,
                        new RecurrenceRuleDto(RecurrenceFrequency.MONTHLY,1,null,null,new SourceDateDto(1446,1,1,null)))));
    }
    @Test void previewRejectsMoreThanMicrosecondClockPrecision() {
        var date=new SourceDateDto(1445,9,1,"09:00:00.1234567");
        var error=assertThrows(ResponseStatusException.class, () -> service.previewRecurrence("owner",
                new RecurrencePreviewRequest(false,"UTC",CalendarSystem.HIJRI,date,date,null)));
        assertEquals(400,error.getStatusCode().value());
    }
}
