package net.bp4k.locationlens.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import net.bp4k.locationlens.dto.CreateEventRequest;
import net.bp4k.locationlens.dto.EventResponse;
import net.bp4k.locationlens.dto.UpdateEventRequest;
import net.bp4k.locationlens.service.EventService;

@RestController
@RequestMapping("/api/v1")
public class EventController {
    private final EventService events;

    public EventController(EventService events) { this.events = events; }

    @GetMapping("/calendars/{calendarId}/events")
    public List<EventResponse> getEvents(@AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId) {
        return events.getEvents(jwt.getSubject(), calendarId);
    }

    @GetMapping("/events/{eventId}")
    public EventResponse getEvent(@AuthenticationPrincipal Jwt jwt, @PathVariable String eventId) {
        return events.getEvent(jwt.getSubject(), eventId);
    }

    @PostMapping("/events")
    public ResponseEntity<EventResponse> createEvent(@AuthenticationPrincipal Jwt jwt,
            @RequestBody CreateEventRequest request) {
        EventResponse event = events.createEvent(jwt.getSubject(), request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{eventId}").buildAndExpand(event.id()).toUri();
        return ResponseEntity.created(location).body(event);
    }

    @PutMapping("/events/{eventId}")
    public EventResponse updateEvent(@AuthenticationPrincipal Jwt jwt, @PathVariable String eventId,
            @RequestBody UpdateEventRequest request) {
        return events.updateEvent(jwt.getSubject(), eventId, request);
    }

    @DeleteMapping("/events/{eventId}")
    public ResponseEntity<Void> deleteEvent(@AuthenticationPrincipal Jwt jwt, @PathVariable String eventId) {
        events.deleteEvent(jwt.getSubject(), eventId);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> concurrentUpdate(OptimisticLockingFailureException error) {
        return ResponseEntity.status(409).body(Map.of("code", "EVENT_CONFLICT",
                "message", "Event changed. Reload it before editing again."));
    }

    @ExceptionHandler(EventService.InvalidEventException.class)
    public ResponseEntity<Map<String, Object>> invalidEvent(EventService.InvalidEventException error) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_EVENT", "message", error.getMessage(),
                "fieldErrors", error.getFieldErrors()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> invalidJson(HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_EVENT", "message", "Provide valid event JSON."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> statusError(ResponseStatusException error) {
        String code = switch (error.getStatusCode().value()) {
            case 403 -> "EVENT_ACCESS_DENIED";
            case 409 -> "EVENT_CONFLICT";
            case 404 -> "Event not found".equals(error.getReason()) ? "EVENT_NOT_FOUND" : "CALENDAR_NOT_FOUND";
            default -> "REQUEST_FAILED";
        };
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("code", code,
                "message", error.getReason() == null ? code : error.getReason()));
    }
}
