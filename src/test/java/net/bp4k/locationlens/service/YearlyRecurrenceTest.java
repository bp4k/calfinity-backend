package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import java.util.*;
import net.bp4k.locationlens.calendar.*;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.server.ResponseStatusException;

/** Behavioral contract tests; MC/DC independence tests are a separate later step. */
class YearlyRecurrenceTest {
    final CalendarConversionService conversion = new CalendarConversionService(List.of(
            new GregorianConverter(), new HijriConverter(), new MalayalamConverter()));
    final RecurrenceService service = new RecurrenceService(500, conversion);

    SourceDateDto first(CalendarSystem system) {
        return new SourceDateDto(switch(system) {
            case GREGORIAN -> 2024; case HIJRI -> 1445; case MALAYALAM -> 1201;
        }, 1, 1, null);
    }
    LocalDate project(SourceDateDto date, CalendarSystem system) {
        return conversion.toGregorian(new SourceDate(date.year(), date.month(), date.day(), null), system).date();
    }
    List<EventOccurrenceResponse> preview(CalendarSystem system, SourceDateDto start, int interval,
            Integer count, SourceDateDto until) {
        return service.previewRecurrence("owner", new RecurrencePreviewRequest(true, "UTC", system,
                start, start, new RecurrenceRuleDto(RecurrenceFrequency.YEARLY, interval, null, count, until)));
    }
    @ParameterizedTest @EnumSource(CalendarSystem.class)
    void intervalsAdvanceSourceYearsAndBothLimitsUseTheEarlierBoundary(CalendarSystem system) {
        var start = first(system);
        var until = new SourceDateDto(start.year()+4, 1, 1, null);
        var result = preview(system, start, 2, 10, until);
        assertEquals(3, result.size());
        for (int i=0; i<3; i++) {
            var expected = new SourceDateDto(start.year()+2*i, 1, 1, null);
            assertEquals(expected, result.get(i).sourceDate());
            assertEquals(project(expected,system).atStartOfDay(ZoneOffset.UTC).toInstant(), result.get(i).gregorianStart());
            assertEquals(Duration.ofDays(1), Duration.between(result.get(i).gregorianStart(),result.get(i).gregorianEnd()));
        }
        assertEquals(2,preview(system,start,2,2,until).size());
        assertEquals(3,preview(system,start,2,null,until).size());
        assertEquals(1,preview(system,start,2,null,start).size());
    }
    @Test void leapDaySkipsYearsWithoutClampingAndDoesNotConsumeCount() {
        assertEquals(List.of(LocalDate.of(2024,2,29),LocalDate.of(2028,2,29),LocalDate.of(2032,2,29)),
                service.expandDates(LocalDate.of(2024,2,29),new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,3,null)));
        assertEquals(1,preview(CalendarSystem.GREGORIAN,new SourceDateDto(2024,2,29,null),1,null,
                new SourceDateDto(2027,12,31,null)).size());
        assertEquals(List.of(LocalDate.of(2096,2,29),LocalDate.of(2104,2,29)),
                GregorianRecurrence.dates(LocalDate.of(2096,2,29),RecurrenceFrequency.YEARLY,4,null,2,null,500));
    }
    @ParameterizedTest @EnumSource(value=CalendarSystem.class,names={"HIJRI","MALAYALAM"})
    void nonexistentSourceDaysAreSkippedWithoutDrifting(CalendarSystem system) {
        // Locate a real short-year transition using the actual calendar converter.
        // Expected dates are enumerated independently, never by clamping plusYears.
        int base=system==CalendarSystem.HIJRI ? 1440 : 1190;
        SourceDateDto anchor=null;
        for(int year=base;year<base+20 && anchor==null;year++) {
            for(int month=1;month<=12 && anchor==null;month++) {
                for(int day=30;day<=(system==CalendarSystem.HIJRI?30:32);day++) {
                    var valid=new SourceDate(year,month,day,null);
                    if(conversion.validateSourceDate(valid,system).valid()
                            && !conversion.validateSourceDate(new SourceDate(year+1,month,day,null),system).valid()) {
                        anchor=new SourceDateDto(year,month,day,null); break;
                    }
                }
            }
        }
        assertNotNull(anchor,"Fixture must include a valid date missing the following year");
        var expected=new ArrayList<SourceDateDto>();
        for(int year=anchor.year();expected.size()<4;year++) {
            if(conversion.validateSourceDate(new SourceDate(year,anchor.month(),anchor.day(),null),system).valid())
                expected.add(new SourceDateDto(year,anchor.month(),anchor.day(),null));
        }
        assertEquals(expected,preview(system,anchor,1,4,null).stream().map(EventOccurrenceResponse::sourceDate).toList());
    }
    @ParameterizedTest @EnumSource(CalendarSystem.class)
    void timedYearlyEventsPreserveLocalClockAndDuration(CalendarSystem system) {
        var start=first(system);
        var from=new SourceDateDto(start.year(),1,1,"09:00:00.123456");
        var to=new SourceDateDto(start.year(),1,2,"10:30:00.123456");
        var result=service.previewRecurrence("owner",new RecurrencePreviewRequest(false,"America/New_York",system,from,to,
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,3,null)));
        for(var occurrence:result) {
            assertEquals(LocalTime.of(9,0,0,123456000),occurrence.gregorianStart().atZone(ZoneId.of("America/New_York")).toLocalTime());
            assertEquals(Duration.ofHours(25).plusMinutes(30),Duration.between(occurrence.gregorianStart(),occurrence.gregorianEnd()));
        }
    }
    @ParameterizedTest @EnumSource(CalendarSystem.class)
    void untilBeforeTheAnniversaryExcludesThatYearsCandidate(CalendarSystem system) {
        var base=first(system);
        var start=new SourceDateDto(base.year(),6,15,null);
        var until=new SourceDateDto(base.year()+1,6,14,null);
        assertEquals(List.of(start),preview(system,start,1,null,until).stream()
                .map(EventOccurrenceResponse::sourceDate).toList());
    }
    @Test void validationLimitsAndUnsupportedYearsRemainClientErrors() {
        var start=LocalDate.of(2024,1,1);
        for(var rule:List.of(
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,0,null,2,null),
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,0,null),
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,501,null),
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,null,null),
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,Set.of(DayOfWeek.MONDAY),2,null),
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,2,new SourceDateDto(2023,1,1,null)))) {
            assertEquals(400,assertThrows(ResponseStatusException.class,()->service.expandDates(start,rule)).getStatusCode().value());
        }
        assertEquals(400,assertThrows(ResponseStatusException.class,()->preview(CalendarSystem.HIJRI,
                new SourceDateDto(1600,12,1,null),1,2,null)).getStatusCode().value());
        var small=new RecurrenceService(2,conversion);
        assertThrows(ResponseStatusException.class,()->small.expandDates(start,
                new RecurrenceRuleDto(RecurrenceFrequency.YEARLY,1,null,null,new SourceDateDto(2026,1,1,null))));
        assertEquals(1,preview(CalendarSystem.GREGORIAN,new SourceDateDto(9999,1,1,null),Integer.MAX_VALUE,1,null).size());
    }
}
