package net.bp4k.locationlens.calendar;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.enums.CalendarSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ICalendarWriterTest {
    private EventOccurrenceResponse event(String title, boolean allDay) {
        return new EventOccurrenceResponse("stable-id", "calendar", title, "Line 1\r\nLine 2", "Room; A, B",
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z"),
                allDay, CalendarSystem.GREGORIAN, null);
    }
    @Test void writesAllDayDatesAndExclusiveEnd() {
        String result = ICalendarWriter.write(List.of(event("Holiday", true)), Instant.EPOCH);
        assertTrue(result.contains("DTSTART;VALUE=DATE:20261201\r\n"));
        assertTrue(result.contains("DTEND;VALUE=DATE:20261202\r\n"));
        assertTrue(result.contains("UID:stable-id@calfinity\r\n"));
        assertTrue(result.endsWith("END:VCALENDAR\r\n"));
    }
    @Test void escapesTextAndPreventsPropertyInjection() {
        String result = ICalendarWriter.write(List.of(event("Title\r\nATTENDEE:evil", false)), Instant.EPOCH);
        assertTrue(result.contains("SUMMARY:Title\\nATTENDEE:evil\r\n"));
        assertTrue(result.contains("LOCATION:Room\\; A\\, B\r\n"));
        assertTrue(result.contains("DTSTART:20261201T000000Z"));
        assertFalse(result.contains("\r\nATTENDEE:"));
    }
    @Test void foldsAtUtf8OctetBoundariesWithoutSplittingCharacters() {
        String title = "日😀".repeat(60);
        String result = ICalendarWriter.write(List.of(event(title, true)), Instant.EPOCH);
        for (String line : result.split("\r\n")) {
            assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= 75);
        }
        assertTrue(result.replace("\r\n ", "").contains("SUMMARY:" + title));
    }
    @Test void emptyCalendarIsValidAndContainsNoEvents() {
        String result = ICalendarWriter.write(List.of(), Instant.EPOCH);
        assertTrue(result.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0"));
        assertFalse(result.contains("BEGIN:VEVENT"));
    }
}
