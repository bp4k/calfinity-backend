package net.bp4k.locationlens.calendar;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;

/** RFC 5545 serialization for the currently supported one-time event model. */
public final class ICalendarWriter {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private ICalendarWriter() { }

    public static String write(List<EventOccurrenceResponse> events, Instant generatedAt) {
        StringBuilder output = new StringBuilder();
        line(output, "BEGIN:VCALENDAR");
        line(output, "VERSION:2.0");
        line(output, "PRODID:-//Calfinity//Calendar Publishing//EN");
        line(output, "CALSCALE:GREGORIAN");
        for (EventOccurrenceResponse event : events) {
            line(output, "BEGIN:VEVENT");
            String instance = event.recurring() ? "-" + event.sourceDate().year() + "-"
                    + event.sourceDate().month() + "-" + event.sourceDate().day() : "";
            line(output, "UID:" + escape(event.eventId()) + instance + "@calfinity");
            line(output, "DTSTAMP:" + UTC.format(generatedAt));
            String parameter = event.allDay() ? ";VALUE=DATE:" : ":";
            DateTimeFormatter formatter = event.allDay() ? DATE : UTC;
            line(output, "DTSTART" + parameter + formatter.format(event.gregorianStart()));
            if (event.gregorianEnd().isAfter(event.gregorianStart())) {
                line(output, "DTEND" + parameter + formatter.format(event.gregorianEnd()));
            }
            line(output, "SUMMARY:" + escape(event.title()));
            if (event.description() != null) line(output, "DESCRIPTION:" + escape(event.description()));
            if (event.location() != null) line(output, "LOCATION:" + escape(event.location()));
            line(output, "END:VEVENT");
        }
        line(output, "END:VCALENDAR");
        return output.toString();
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\r\n", "\n").replace("\r", "\n")
                .replace("\n", "\\n").replace(";", "\\;").replace(",", "\\,");
    }

    private static void line(StringBuilder output, String value) {
        int bytes = 0;
        for (int offset = 0; offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            String character = new String(Character.toChars(codePoint));
            int length = character.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + length > 75) {
                output.append("\r\n ");
                bytes = 1;
            }
            output.append(character);
            bytes += length;
            offset += Character.charCount(codePoint);
        }
        output.append("\r\n");
    }
}
