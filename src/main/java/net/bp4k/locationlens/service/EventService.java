package net.bp4k.locationlens.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.dto.CreateEventRequest;
import net.bp4k.locationlens.dto.EventResponse;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.dto.UpdateEventRequest;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.EventStatus;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.EventRepository;

@Service
public class EventService {
    private final EventRepository events;
    private final RecurrenceService recurrence;
    private final CalendarRepository calendars;
    private final CalendarPermissionService permissions;
    private final CalendarConversionService conversion;

    public EventService(EventRepository events, CalendarRepository calendars,
            CalendarPermissionService permissions, RecurrenceService recurrence,
            CalendarConversionService conversion) {
        this.events = events;
        this.recurrence = recurrence;
        this.calendars = calendars;
        this.permissions = permissions;
        this.conversion = conversion;
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getEvents(String userId, String calendarId) {
        permissions.requireRole(userId, calendarId, CalendarRole.VIEWER);
        return events
                .findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        calendarId, EventStatus.ACTIVE)
                .stream().map(EventService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(String userId, String eventId) {
        EventEntity event = activeEvent(eventId);
        permissions.requireRole(userId, event.getCalendar().getId(), CalendarRole.VIEWER);
        return toResponse(event);
    }

    @Transactional
    public EventResponse createEvent(String userId, CreateEventRequest request) {
        return toResponse(events.saveAndFlush(validatedEvent(userId, request)));
    }

    @Transactional
    public EventResponse updateEvent(String userId, String eventId, UpdateEventRequest request) {
        EventEntity event = activeEvent(eventId);
        permissions.requireRole(userId, event.getCalendar().getId(), CalendarRole.EDITOR);
        if (request == null || request.version() == null || request.version() < 0) {
            throw new InvalidEventException(Map.of("version", "Provide the event version."));
        }
        if (request.version() != event.getVersion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Event changed. Reload it before editing again.");
        }
        if (!event.getCalendar().getId().equals(request.calendarId())) {
            throw new InvalidEventException(Map.of("calendarId", "Keep the event in its current calendar."));
        }
        EventEntity updated = validatedEvent(userId, request.eventFields());
        event.setTitle(updated.getTitle());
        event.setDescription(updated.getDescription());
        event.setLocation(updated.getLocation());
        event.setAllDay(updated.isAllDay());
        event.setTimeZone(updated.getTimeZone());
        event.setSourceSystem(updated.getSourceSystem());
        event.setSourceStart(updated.getSourceStart());
        event.setSourceEnd(updated.getSourceEnd());
        event.setRecurrence(updated.getRecurrence());
        // Flush here so concurrent updates are reported as conflicts, never successful saves.
        return toResponse(events.saveAndFlush(event));
    }

    @Transactional
    public void deleteEvent(String userId, String eventId) {
        EventEntity event = activeEvent(eventId);
        permissions.requireRole(userId, event.getCalendar().getId(), CalendarRole.EDITOR);
        event.setStatus(EventStatus.DELETED);
        events.saveAndFlush(event);
    }

    private EventEntity activeEvent(String eventId) {
        return events.findByIdAndStatusAndCalendar_DeletedAtIsNull(eventId, EventStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
    }

    private EventEntity validatedEvent(String userId, CreateEventRequest request) {
        if (request == null || request.calendarId() == null || request.calendarId().isBlank()) {
            throw new InvalidEventException(Map.of("calendarId", "Choose a calendar."));
        }
        // Check current membership on every save, including a form opened before access was revoked.
        permissions.requireRole(userId, request.calendarId(), CalendarRole.EDITOR);
        Map<String, String> errors = new LinkedHashMap<>();
        String title = request.title() == null ? "" : request.title().trim();
        if (title.isEmpty() || title.length() > 255) {
            errors.put("title", "Enter a title of 1-255 characters.");
        }
        String location = request.location() == null ? null : request.location().trim();
        if (location != null && location.length() > 255) {
            errors.put("location", "Location must be at most 255 characters.");
        }
        if (request.allDay() == null) errors.put("allDay", "Specify whether the event is all-day.");
        if (request.sourceSystem() == null) {
            errors.put("sourceSystem", "Choose a calendar system.");
        }
        // EC1: R = recurrence present, S = system present, N = system is non-Gregorian.
        if (request.recurrence() != null && request.sourceSystem() != null
                && request.sourceSystem() != CalendarSystem.GREGORIAN) {
            errors.put("recurrence", "Recurring events currently support Gregorian dates only.");
        }
        boolean allDay = Boolean.TRUE.equals(request.allDay());
        SourceDate start = validateDate(request.sourceStart(), request.sourceSystem(), allDay, "sourceStart", errors);
        SourceDate end = request.sourceEnd() == null ? null
                : validateDate(request.sourceEnd(), request.sourceSystem(), allDay, "sourceEnd", errors);
        ZoneId zone = null;
        if (!allDay) {
            try {
                if (request.timeZone() == null || request.timeZone().isBlank()) {
                    throw new DateTimeException("Missing time zone");
                }
                zone = ZoneId.of(request.timeZone());
                if (request.timeZone().length() > 255) throw new DateTimeException("Time zone too long");
            } catch (DateTimeException exception) {
                errors.put("timeZone", "Enter a valid time zone, such as America/New_York.");
            }
        }
        // EC2: S = start valid, E = end valid, A = all-day, D = end not after start.
        if (start != null && end != null && allDay
                && !date(start, request.sourceSystem()).isBefore(date(end, request.sourceSystem()))) {
            errors.put("sourceEnd", "The exclusive end date must be after the start date.");
        }
        // EC3: T = timed event, Z = valid time zone.
        if (!allDay && zone != null) {
            validateOffset(start, request.sourceSystem(), zone, "sourceStart", errors);
            validateOffset(end, request.sourceSystem(), zone, "sourceEnd", errors);
            // EC4: S = start valid, E = end valid, V = no prior errors, D = end not after start.
            if (start != null && end != null && errors.isEmpty()
                    && !date(start, request.sourceSystem()).atTime(start.getTime()).atZone(zone).toInstant()
                    .isBefore(date(end, request.sourceSystem()).atTime(end.getTime()).atZone(zone).toInstant())) {
                errors.put("sourceEnd", "End must be after start.");
            }
        }
        if (!errors.isEmpty()) throw new InvalidEventException(errors);
        if (request.recurrence() != null) {
            try {
                var dates = recurrence.expandDates(date(start, request.sourceSystem()), request.recurrence());
                if (dates.getLast().getYear() > 9999) throw new DateTimeException("Year out of range");
            } catch (ResponseStatusException | DateTimeException exception) {
                throw new InvalidEventException(Map.of("recurrence", "Invalid recurrence: " + exception.getMessage()));
            }
        }
        var calendar = calendars.findByIdAndDeletedAtIsNull(request.calendarId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Calendar not found"));
        EventEntity event = new EventEntity(calendar, userId, title, allDay,
                allDay ? null : zone.getId(), request.sourceSystem(), start, end);
        event.setRecurrence(request.recurrence());
        event.setDescription(request.description());
        event.setLocation(location);
        return event;
    }

    private SourceDate validateDate(SourceDateDto value, CalendarSystem system, boolean allDay,
            String field, Map<String, String> errors) {
        if (value == null) {
            errors.put(field, "Enter a valid date.");
            return null;
        }
        if (system == null) return null;
        try {
            // EC5: G = Gregorian, L = year below 1, H = year above 9999.
            if (system == CalendarSystem.GREGORIAN && (value.year() < 1 || value.year() > 9999)) {
                throw new DateTimeException("Year out of range");
            }
            LocalTime time = null;
            if (allDay) {
                if (value.time() != null && !value.time().isBlank()) {
                    throw new DateTimeException("All-day dates have no time");
                }
            } else {
                if (value.time() == null || value.time().isBlank()) throw new DateTimeException("Time required");
                time = LocalTime.parse(value.time());
                if (time.getNano() % 1000 != 0) throw new DateTimeException("Use microsecond precision or less");
            }
            SourceDate source = new SourceDate(value.year(), value.month(), value.day(), time);
            var validation = conversion.validateSourceDate(source, system);
            if (!validation.valid()) {
                throw new DateTimeException(validation.errors().values().iterator().next());
            }
            return source;
        } catch (DateTimeException exception) {
            errors.put(field, (allDay ? "Enter a valid date without a time. "
                    : "Enter a valid date and time (up to six fractional second digits). ")
                    + exception.getMessage());
            return null;
        }
    }

    private void validateOffset(SourceDate value, CalendarSystem system, ZoneId zone,
            String field, Map<String, String> errors) {
        // EC6: D = date present, O = local time has zero or multiple valid offsets.
        if (value != null && zone.getRules().getValidOffsets(date(value, system).atTime(value.getTime())).size() != 1) {
            errors.put(field, "This time is skipped or repeated by a daylight-saving change. Choose another time.");
        }
    }

    private LocalDate date(SourceDate value, CalendarSystem system) {
        return conversion.toGregorian(value, system).date();
    }

    private static SourceDateDto toDto(SourceDate value) {
        return value == null ? null : new SourceDateDto(value.getYear(), value.getMonth(), value.getDay(),
                value.getTime() == null ? null : value.getTime().toString());
    }

    private static EventResponse toResponse(EventEntity event) {
        return new EventResponse(event.getId(), event.getCalendar().getId(), event.getTitle(),
                event.getDescription(), event.getLocation(), event.isAllDay(), event.getTimeZone(),
                event.getSourceSystem(), toDto(event.getSourceStart()), toDto(event.getSourceEnd()), event.getRecurrence(), event.getVersion());
    }

    public static class InvalidEventException extends RuntimeException {
        private final Map<String, String> fieldErrors;

        InvalidEventException(Map<String, String> fieldErrors) {
            super("Check the highlighted event fields.");
            this.fieldErrors = Map.copyOf(fieldErrors);
        }

        public Map<String, String> getFieldErrors() { return fieldErrors; }
    }
}
