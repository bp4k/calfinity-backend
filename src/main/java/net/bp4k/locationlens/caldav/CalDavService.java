package net.bp4k.locationlens.caldav;

import java.time.Instant;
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
        String data = stored != null && stored.version() == event.version() ? stored.data()
                : CalDavCalendar.write(event, uid, modified, stored == null ? null : stored.data());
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
