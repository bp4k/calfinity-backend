package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.util.*;
import net.bp4k.locationlens.calendar.*;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Masking MC/DC for the yearly decisions labelled GY1-GY4 and SY1-SY7.
 * A dash means a condition is masked by Java's short-circuit evaluation.
 * These tests complement, rather than equate MC/DC with, JaCoCo branch coverage.
 *
 * <pre>
 * SY1 dispatch A nonGregorian, B yearly:
 *   D1 (F,-) Gregorian/yearly; D2 (T,T) Hijri/yearly; D3 (T,F) Hijri/daily.
 *   A pair D1/D2 holds yearly true; B pair D2/D3 holds nonGregorian true.
 * GY2/SY5 year guard A untilPresent, B yearPastUntil:
 *   L1 (F,-) count-only, L2 (T,F) inclusive anniversary,
 *   L3 (T,T) next candidate year beyond until.
 *   A pair L1b/L3; B pair L2/L3 (L2 is observed before L3 in until-only).
 * GY4/SY7 date guard A untilPresent, B candidateAfterUntil:
 *   L1 (F,-) count-only, L2 (T,F) anniversary included,
 *   L4 (T,T) next anniversary one day beyond until in the same year.
 *   A pair L1/L4; B pair L2/L4. Year guard remains false at L4.
 * SY2 until-null selection: L1 true / L2 false.
 * SY3 count-null selection: L1 false / L3 true.
 * GY1/SY4 loop: L1 enters with size 0, exits at requested count 2.
 * GY3/SY6 skip: K tests exercise valid/missing/valid anchored dates.
 * </pre>
 *
 * <p>For nullable guards the absent limit masks B; unique-cause pairs that
 * dereference an absent limit are infeasible. The stated pairs use masking
 * MC/DC. All inputs go through public entry points; no private-method access.
 */
class YearlyRecurrenceMcdcTest {
    private final CalendarConversionService conversion = new CalendarConversionService(List.of(
            new GregorianConverter(), new HijriConverter(), new MalayalamConverter()));
    private final RecurrenceService service = new RecurrenceService(500, conversion);

    private SourceDateDto date(int year, int month, int day) {
        return new SourceDateDto(year, month, day, null);
    }
    private LocalDate project(SourceDateDto source, CalendarSystem system) {
        return conversion.toGregorian(new SourceDate(source.year(), source.month(), source.day(), null),system).date();
    }
    private List<LocalDate> expand(CalendarSystem system, SourceDateDto start,
            RecurrenceFrequency frequency, Integer count, SourceDateDto until) {
        return service.expandDates(project(start,system),
                new RecurrenceRuleDto(frequency,1,null,count,until),system);
    }

    @Test void dispatchIndependenceD1D2D3() {
        var gregorian=date(2024,6,15);
        var hijri=conversion.fromGregorian(new GregorianDate(project(gregorian,CalendarSystem.GREGORIAN),null),CalendarSystem.HIJRI);
        var source=date(hijri.getYear(),hijri.getMonth(),hijri.getDay());
        // D1: A=F, B=yearly=T (masked). Gregorian fallback keeps Gregorian month/day.
        assertEquals(List.of(LocalDate.of(2024,6,15),LocalDate.of(2025,6,15)),
                expand(CalendarSystem.GREGORIAN,gregorian,RecurrenceFrequency.YEARLY,2,null));
        // D2: A=T, B=T. Only A changes from D1; source-year dispatch must occur.
        var annual=expand(CalendarSystem.HIJRI,source,RecurrenceFrequency.YEARLY,2,null);
        assertEquals(List.of(project(source,CalendarSystem.HIJRI),
                project(date(source.year()+1,source.month(),source.day()),CalendarSystem.HIJRI)),annual);
        // D3: A=T, B=F. Only B changes from D2; daily fallback must occur.
        assertEquals(List.of(annual.getFirst(),annual.getFirst().plusDays(1)),
                expand(CalendarSystem.HIJRI,source,RecurrenceFrequency.DAILY,2,null));
    }

    @ParameterizedTest @EnumSource(CalendarSystem.class)
    void limitGuardIndependenceL1L2L3L4(CalendarSystem system) {
        int year=switch(system) { case GREGORIAN -> 2024; case HIJRI -> 1445; case MALAYALAM -> 1201; };
        var start=date(year,6,15);
        var anniversary=date(year+1,6,15);
        var expected=List.of(project(start,system),project(anniversary,system));
        // L1: both guards (F,-); SY2=true, SY3=false. Loop true then false at count=2.
        assertEquals(expected,expand(system,start,RecurrenceFrequency.YEARLY,2,null));
        // L1b: no until; reach year+2 (the same candidate year stopped by L3).
        // This keeps the conceptual year comparison true while A changes from
        // absent to present. With no limit Java masks B and generation continues.
        assertEquals(List.of(expected.getFirst(),expected.get(1),project(date(year+2,6,15),system)),
                expand(system,start,RecurrenceFrequency.YEARLY,3,null));
        // L2: both guards (T,F), including equality at anniversary; count stops the loop.
        assertEquals(expected,expand(system,start,RecurrenceFrequency.YEARLY,2,anniversary));
        // L3: year guard progresses (T,F)->(T,T); count absent (SY3=true).
        // No date comparison occurs for the year after the inclusive end year.
        assertEquals(expected,expand(system,start,RecurrenceFrequency.YEARLY,null,anniversary));
        // L4: year guard (T,F), date guard (T,T) at next year's anniversary.
        // Compared with L2 only the date comparison changes: equality becomes after.
        assertEquals(List.of(expected.getFirst()),expand(system,start,RecurrenceFrequency.YEARLY,2,date(year+1,6,14)));
    }

    @Test void gregorianSkipDecisionK1() {
        // GY3=false at 2024 and 2028; true at 2025-2027. Anchor never clamps to Feb 28.
        assertEquals(List.of(LocalDate.of(2024,2,29),LocalDate.of(2028,2,29)),
                GregorianRecurrence.dates(LocalDate.of(2024,2,29),RecurrenceFrequency.YEARLY,1,null,2,null,500));
    }

    @ParameterizedTest @EnumSource(value=CalendarSystem.class,names={"HIJRI","MALAYALAM"})
    void sourceSkipDecisionK2(CalendarSystem system) {
        // Find an actual valid/missing annual transition in each converter's calendar.
        // The fixture uses direct date validation, independently of recurrence expansion.
        int base=system==CalendarSystem.HIJRI?1440:1190;
        SourceDateDto anchor=null;
        for(int year=base;year<base+20 && anchor==null;year++)
            for(int month=1;month<=12 && anchor==null;month++)
                for(int day=30;day<=(system==CalendarSystem.HIJRI?30:32);day++)
                    if(valid(year,month,day,system) && !valid(year+1,month,day,system)) {
                        anchor=date(year,month,day); break;
                    }
        assertNotNull(anchor,"Need a calendar date absent in the following year");
        int next=anchor.year()+2;
        while(!valid(next,anchor.month(),anchor.day(),system)) next++;
        // SY6=false for anchor/next, true for the intervening missing date(s).
        assertEquals(List.of(project(anchor,system),project(date(next,anchor.month(),anchor.day()),system)),
                expand(system,anchor,RecurrenceFrequency.YEARLY,2,null));
    }
    private boolean valid(int year,int month,int day,CalendarSystem system) {
        return conversion.validateSourceDate(new SourceDate(year,month,day,null),system).valid();
    }
}
