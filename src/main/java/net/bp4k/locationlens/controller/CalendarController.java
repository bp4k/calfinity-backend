package net.bp4k.locationlens.controller;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import net.bp4k.locationlens.dto.CalendarResponse;
import net.bp4k.locationlens.dto.CreateCalendarRequest;
import net.bp4k.locationlens.dto.UpdateCalendarRequest;
import net.bp4k.locationlens.service.CalendarService;

@RestController
@RequestMapping("/api/v1/calendars")
public class CalendarController {

    private final CalendarService calendarService;

    public CalendarController(CalendarService calendarService) {
        this.calendarService = calendarService;
    }

    @GetMapping
    public List<CalendarResponse> getCalendars(
            @AuthenticationPrincipal Jwt jwt) {
        return calendarService.getUserCalendars(jwt.getSubject());
    }

    @GetMapping("/{calendarId}")
    public CalendarResponse getCalendar(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId) {
        return calendarService.getCalendar(jwt.getSubject(), calendarId);
    }

    @PostMapping
    public ResponseEntity<CalendarResponse> createCalendar(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody CreateCalendarRequest request) {
        CalendarResponse calendar = calendarService.createCalendar(
                jwt.getSubject(), request);
        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/{calendarId}")
                .buildAndExpand(calendar.id())
                .toUri();
        return ResponseEntity.created(location).body(calendar);
    }

    @PutMapping("/{calendarId}")
    public CalendarResponse updateCalendar(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId,
            @RequestBody UpdateCalendarRequest request) {
        return calendarService.updateCalendar(
                jwt.getSubject(), calendarId, request);
    }

    @DeleteMapping("/{calendarId}")
    public ResponseEntity<Void> deleteCalendar(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId) {
        calendarService.deleteCalendar(jwt.getSubject(), calendarId);
        return ResponseEntity.noContent().build();
    }
}
