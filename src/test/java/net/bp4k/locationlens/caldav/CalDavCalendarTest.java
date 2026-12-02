package net.bp4k.locationlens.caldav;

import java.time.Instant;
import java.util.Set;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.enums.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class CalDavCalendarTest {
    private static String ics(String lines) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//EN\r\nBEGIN:VEVENT\r\nUID:test\r\nDTSTAMP:20270401T000000Z\r\nSUMMARY:Example\r\n"+lines+"END:VEVENT\r\nEND:VCALENDAR\r\n";
    }
    @ParameterizedTest @ValueSource(strings={"DAILY","WEEKLY","MONTHLY","SELECTED_DAYS"})
    void serializesAndReadsEverySupportedRule(String name) {
        RecurrenceFrequency frequency=RecurrenceFrequency.valueOf(name);
        Set<java.time.DayOfWeek> days=frequency==RecurrenceFrequency.SELECTED_DAYS ? Set.of(java.time.DayOfWeek.MONDAY,java.time.DayOfWeek.FRIDAY) : null;
        var rule=new RecurrenceRuleDto(frequency,2,days,4,null);
        var event=new EventResponse("id","calendar","Call, review\nNext line",null,"Room; A",false,"America/New_York",CalendarSystem.GREGORIAN,
                new SourceDateDto(2027,4,5,"10:00"),new SourceDateDto(2027,4,5,"11:00"),rule,7);
        String data=CalDavCalendar.write(event,"stable-uid",Instant.parse("2027-04-01T00:00:00Z"),null);
        var parsed=CalDavCalendar.parse("calendar",data);
        assertEquals("stable-uid",parsed.uid());
        assertEquals(event.title(),parsed.event().title());
        assertEquals(event.location(),parsed.event().location());
        assertEquals(rule,parsed.event().recurrence());
        assertEquals(event.sourceStart(),parsed.event().sourceStart());
    }
    @Test void untilIsInclusiveAndRespectsTheLastStartTime() {
        String dates="DTSTART;TZID=America/New_York:20270405T100000\r\nDTEND;TZID=America/New_York:20270405T110000\r\n";
        assertEquals(18,CalDavCalendar.parse("calendar",ics(dates+"RRULE:FREQ=WEEKLY;UNTIL=20270419T130000Z\r\n")).event().recurrence().endDate().day());
        assertEquals(19,CalDavCalendar.parse("calendar",ics(dates+"RRULE:FREQ=WEEKLY;UNTIL=20270419T140000Z\r\n")).event().recurrence().endDate().day());
    }
    @Test void untilAccountsForLaterDstGapsAndFolds() {
        String gap="DTSTART;TZID=America/New_York:20270313T023000\r\nDTEND;TZID=America/New_York:20270313T033000\r\n";
        assertEquals(13,CalDavCalendar.parse("calendar",ics(gap+"RRULE:FREQ=DAILY;UNTIL=20270314T070000Z\r\n")).event().recurrence().endDate().day());
        String fold="DTSTART;TZID=America/New_York:20271106T014500\r\nDTEND;TZID=America/New_York:20271106T024500\r\n";
        assertEquals(7,CalDavCalendar.parse("calendar",ics(fold+"RRULE:FREQ=DAILY;UNTIL=20271107T061500Z\r\n")).event().recurrence().endDate().day());
    }
    @Test void combinedTerminationLimitsExportAsOneLegalUntil() {
        var rule=new RecurrenceRuleDto(RecurrenceFrequency.WEEKLY,1,null,2,new SourceDateDto(2027,4,30,null));
        var event=new EventResponse("id","calendar","Weekly",null,null,true,null,CalendarSystem.GREGORIAN,
                new SourceDateDto(2027,4,5,null),null,rule,0);
        String data=CalDavCalendar.write(event,"stable",Instant.EPOCH,null);
        assertTrue(data.contains("UNTIL=20270412")); assertFalse(data.contains("COUNT="));
    }
    @Test void supportsDateAndUtcTimeDurationsAndFloatingUtc() {
        var day=CalDavCalendar.parse("calendar",ics("DTSTART;VALUE=DATE:20270405\r\nDURATION:P1W\r\n")).event();
        assertTrue(day.allDay()); assertEquals(12,day.sourceEnd().day());
        var timed=CalDavCalendar.parse("calendar",ics("DTSTART:20270405T100000Z\r\nDURATION:PT90M\r\n")).event();
        assertEquals("UTC",timed.timeZone()); assertEquals("11:30",timed.sourceEnd().time());
        var floating=CalDavCalendar.parse("calendar",ics("DTSTART:20270405T100000\r\n")).event();
        assertEquals("UTC",floating.timeZone()); assertNull(floating.sourceEnd());
    }
    @ParameterizedTest @ValueSource(strings={
        "RRULE:FREQ=YEARLY;COUNT=3", "RRULE:FREQ=MONTHLY;BYDAY=1MO;COUNT=3", "RRULE:FREQ=DAILY;COUNT=3;BYHOUR=10",
        "RRULE:FREQ=MONTHLY;BYMONTHDAY=6;COUNT=3", "RRULE:FREQ=WEEKLY;INTERVAL=2;WKST=SU;BYDAY=MO,FR;COUNT=3",
        "RDATE:20270406T100000Z", "RECURRENCE-ID:20270405T100000Z", "DURATION:-PT1H", "STATUS:CANCELLED"
    })
    void unsupportedRulesAndExceptionsAreRejected(String extra) {
        assertThrows(ResponseStatusException.class,()->CalDavCalendar.parse("calendar",ics("DTSTART:20270405T100000Z\r\n"+extra+"\r\n")));
    }
}
