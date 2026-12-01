package net.bp4k.locationlens.controller;

import java.time.Instant;
import java.time.DateTimeException;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.service.CalendarService;
import net.bp4k.locationlens.service.EventOccurrenceSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/calendars/{calendarId}")
public class OccurrenceController {
    private final CalendarService calendars;
    private final ObjectProvider<EventOccurrenceSource> sources;

    public OccurrenceController(CalendarService calendars, ObjectProvider<EventOccurrenceSource> sources) {
        this.calendars = calendars;
        this.sources = sources;
    }

    @GetMapping("/occurrences")
    public List<EventOccurrenceResponse> getOccurrences(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId,
            @RequestParam Instant start, @RequestParam Instant end) {
        // Check access before querying event data or disclosing storage availability.
        calendars.getCalendar(jwt.getSubject(), calendarId);
        boolean validRange;
        try {
            validRange = start.isBefore(end)
                    && !end.isAfter(start.atOffset(ZoneOffset.UTC).plusMonths(12).toInstant());
        } catch (DateTimeException error) {
            validRange = false;
        }
        if (!validRange) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Start must precede end and the range must not exceed 12 months.");
        }
        EventOccurrenceSource source = sources.getIfAvailable();
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Event storage is not connected yet.");
        }
        return source.findOccurrences(calendarId, start, end).stream()
                .filter(event -> calendarId.equals(event.calendarId()))
                .filter(event -> event.gregorianStart().isBefore(end)
                        && (event.gregorianEnd().isAfter(start)
                        || event.gregorianStart().equals(event.gregorianEnd())
                        && !event.gregorianStart().isBefore(start)))
                .sorted(Comparator.comparing(EventOccurrenceResponse::gregorianStart)
                        .thenComparing(EventOccurrenceResponse::eventId))
                .toList();
    }

    @GetMapping(value = "/calendar.ics", produces = "text/calendar;charset=UTF-8")
    public ResponseEntity<String> exportCalendar(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId,
            @RequestParam Instant start, @RequestParam Instant end) {
        List<EventOccurrenceResponse> events = getOccurrences(jwt, calendarId, start, end);
        return ResponseEntity.ok()
                .header("Cache-Control", "private, no-store")
                .header("Content-Disposition", "attachment; filename=calendar.ics")
                .body(net.bp4k.locationlens.calendar.ICalendarWriter.write(events, Instant.now()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException error) {
        String code = switch (error.getStatusCode().value()) {
            case 400 -> "INVALID_RANGE";
            case 403 -> "CALENDAR_ACCESS_DENIED";
            case 404 -> "CALENDAR_NOT_FOUND";
            case 422 -> "EVENT_CONVERSION_FAILED";
            case 503 -> "EVENT_STORAGE_UNAVAILABLE";
            default -> "REQUEST_FAILED";
        };
        return ResponseEntity.status(error.getStatusCode())
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(Map.of(
                "code", code, "message", error.getReason() == null ? code : error.getReason()));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<Map<String, String>> handleInvalidDate(Exception error) {
        return ResponseEntity.badRequest().contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(Map.of("code", "INVALID_RANGE",
                "message", "Provide start and end as ISO-8601 timestamps with an offset."));
    }
}
