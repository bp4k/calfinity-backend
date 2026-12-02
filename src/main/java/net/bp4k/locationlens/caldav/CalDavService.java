package net.bp4k.locationlens.caldav;

import java.time.*;
import net.bp4k.locationlens.enums.CalendarSystem;
import java.util.*;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.repository.EventRepository;
import net.bp4k.locationlens.service.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CalDavService {
    private final CalDavStore store;
    private final EventService events;
    private final EventRepository repository;
    private final CalendarPermissionService permissions;
    private final EventOccurrenceSource occurrences;
    public record Resource(String name, EventResponse event, String uid, String data, String etag, Instant modified) { }
    public record Saved(Resource resource, boolean created) { }
    public CalDavService(CalDavStore store, EventService events, EventRepository repository,
            CalendarPermissionService permissions, EventOccurrenceSource occurrences) {
        this.store = store; this.events = events; this.repository = repository;
        this.permissions = permissions; this.occurrences = occurrences;
    }
    @Transactional(readOnly = true)
    public List<Resource> resources(String user, String calendar) {
        List<EventResponse> definitions = events.getEvents(user, calendar);
        Map<String, CalDavStore.ObjectData> objects = new HashMap<>();
        store.objects(calendar).forEach(object -> objects.put(object.eventId(), object));
        return definitions.stream().map(event -> resource(event, objects.get(event.id()))).toList();
    }
    private Resource resource(EventResponse event, CalDavStore.ObjectData stored) {
        String name = stored == null ? event.id() + ".ics" : stored.name();
        String uid = stored == null ? event.id() + "@calfinity" : stored.uid();
        Instant modified = repository.findById(event.id()).orElseThrow().getUpdatedAt();
        EventResponse display = event;
        List<SourceDateDto> extraDates = List.of();
        if (event.sourceSystem() != CalendarSystem.GREGORIAN) {
            var projected = occurrences.findOccurrences(event.calendarId(), Instant.MIN, Instant.MAX).stream()
                    .filter(item -> item.eventId().equals(event.id())).sorted(Comparator.comparing(EventOccurrenceResponse::gregorianStart)).toList();
            if (projected.isEmpty()) throw error(422, "Event conversion unavailable.");
            var first = projected.getFirst();
            ZoneId zone = event.allDay() ? ZoneOffset.UTC : ZoneId.of(event.timeZone());
            display = new EventResponse(event.id(), event.calendarId(), event.title(), event.description(), event.location(),
                    event.allDay(), event.timeZone(), CalendarSystem.GREGORIAN, source(first.gregorianStart(), zone, event.allDay()),
                    event.sourceEnd() == null ? null : source(first.gregorianEnd(), zone, event.allDay()), null, event.version());
            extraDates = projected.stream().skip(1).map(item -> source(item.gregorianStart(), zone, event.allDay())).toList();
        }
        String data = stored != null && stored.version() == event.version() ? stored.data()
                : CalDavCalendar.writeProjected(display, uid, modified, stored == null ? null : stored.data(), extraDates);
        return new Resource(name, event, uid, data, "\"" + CalDavStore.hash(data) + "\"", modified);
    }
    @Transactional(readOnly = true)
    public List<Resource> query(String user, String calendar, Instant start, Instant end) {
        List<Resource> all = resources(user, calendar);
        if (start == null && end == null) return all;
        Instant from = start == null ? Instant.MIN : start;
        Instant until = end == null ? Instant.MAX : end;
        if (!from.isBefore(until)) throw error(400, "Invalid time range.");
        Set<String> ids = new HashSet<>();
        occurrences.findOccurrences(calendar, from, until).forEach(event -> ids.add(event.eventId()));
        return all.stream().filter(resource -> ids.contains(resource.event().id())).toList();
    }
    @Transactional
    public Saved put(String user, String calendar, String name, String body, String ifMatch, String ifNoneMatch) {
        permissions.requireRole(user, calendar, CalendarRole.EDITOR);
        store.lockCalendar(calendar);
        List<Resource> all = resources(user, calendar);
        Resource current = all.stream().filter(resource -> resource.name().equals(name)).findFirst().orElse(null);
        preconditions(current, ifMatch, ifNoneMatch);
        CalDavCalendar.Parsed parsed = CalDavCalendar.parse(calendar, body);
        if (current != null && !current.uid().equals(parsed.uid())) throw error(403, "UID cannot change.");
        if (all.stream().anyMatch(resource -> resource.uid().equals(parsed.uid()) && !resource.name().equals(name))) throw error(403, "UID already exists in this calendar.");
        CreateEventRequest request = parsed.event();
        if (current != null && current.event().sourceSystem() != CalendarSystem.GREGORIAN) {
            EventResponse original = current.event();
            if (!sameTiming(CalDavCalendar.parse(calendar, current.data()).event(), request) || request.recurrence() != null)
                throw error(403, "Change non-Gregorian dates and recurrence in the web app.");
            request = new CreateEventRequest(calendar, request.title(), request.description(), request.location(), original.allDay(),
                    original.timeZone(), original.sourceSystem(), original.sourceStart(), original.sourceEnd(), original.recurrence());
        }
        EventResponse saved = current == null ? events.createEvent(user, request) : events.updateEvent(user, current.event().id(),
                new UpdateEventRequest(calendar, request.title(), request.description(), request.location(), request.allDay(),
                        request.timeZone(), request.sourceSystem(), request.sourceStart(), request.sourceEnd(), request.recurrence(), current.event().version()));
        // Tombstones are retained for events, but an explicitly recreated resource may reuse its UID.
        store.removeDeletedUid(calendar, parsed.uid());
        var object = new CalDavStore.ObjectData(name, saved.id(), parsed.uid(), parsed.data(), saved.version());
        store.save(calendar, object);
        return new Saved(resource(saved, object), current == null);
    }
    @Transactional
    public void delete(String user, String calendar, String name, String ifMatch) {
        permissions.requireRole(user, calendar, CalendarRole.EDITOR);
        store.lockCalendar(calendar);
        Resource current = resources(user, calendar).stream().filter(resource -> resource.name().equals(name)).findFirst()
                .orElseThrow(() -> error(404, "Event not found."));
        preconditions(current, ifMatch, null);
        events.deleteEvent(user, current.event().id());
    }
    private static SourceDateDto source(Instant instant, ZoneId zone, boolean allDay) {
        var date = instant.atZone(zone);
        return new SourceDateDto(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), allDay ? null : date.toLocalTime().toString());
    }
    private static boolean sameTiming(CreateEventRequest first, CreateEventRequest second) {
        if (!first.allDay().equals(second.allDay())) return false;
        return point(first, false).equals(point(second, false)) && point(first, true).equals(point(second, true));
    }
    private static Instant point(CreateEventRequest event, boolean end) {
        var value = end && event.sourceEnd() != null ? event.sourceEnd() : event.sourceStart();
        var day = LocalDate.of(value.year(), value.month(), value.day());
        if (event.allDay()) return day.plusDays(end && event.sourceEnd() == null ? 1 : 0).atStartOfDay(ZoneOffset.UTC).toInstant();
        return day.atTime(LocalTime.parse(value.time())).atZone(ZoneId.of(event.timeZone())).toInstant();
    }
    private static void preconditions(Resource current, String match, String none) {
        if (match != null && (current == null || !matches(match, current.etag(), false))) throw error(412, "Event changed. Reload it before writing.");
        if (none != null && current != null && matches(none, current.etag(), true)) throw error(412, "Event already exists.");
        if (current != null && match == null) throw error(428, "If-Match is required when updating or deleting an event.");
    }
    public static boolean matches(String header, String etag, boolean weak) {
        if (header == null) return false;
        return Arrays.stream(header.split(",")).map(String::trim)
                .anyMatch(tag -> tag.equals("*") || tag.equals(etag) || weak && tag.equals("W/" + etag));
    }
    static ResponseStatusException error(int status, String message) { return new ResponseStatusException(HttpStatus.valueOf(status), message); }
}
