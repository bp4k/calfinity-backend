package net.bp4k.locationlens.service;

import java.time.*;
import java.time.chrono.HijrahDate;
import java.util.List;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.EventStatus;
import net.bp4k.locationlens.repository.EventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Projects the currently persisted one-time events into Gregorian display dates. */
@Service
public class StoredEventOccurrenceSource implements EventOccurrenceSource {
    private final EventRepository events;

    public StoredEventOccurrenceSource(EventRepository events) {
        this.events = events;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventOccurrenceResponse> findOccurrences(String calendarId, Instant start, Instant end) {
        return events.findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        calendarId, EventStatus.ACTIVE).stream()
                .map(this::toOccurrence)
                .filter(event -> event.gregorianStart().isBefore(end)
                        && (event.gregorianEnd().isAfter(start)
                        || event.gregorianStart().equals(event.gregorianEnd())
                        && !event.gregorianStart().isBefore(start)))
                .toList();
    }

    private EventOccurrenceResponse toOccurrence(EventEntity event) {
        try {
            SourceDate source = event.getSourceStart();
            LocalDate date = date(source, event.getSourceSystem());
            Instant start;
            Instant end;
            if (event.isAllDay()) {
                start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
                LocalDate endDate = event.getSourceEnd() == null ? date.plusDays(1)
                        : date(event.getSourceEnd(), event.getSourceSystem());
                end = endDate.atStartOfDay(ZoneOffset.UTC).toInstant();
            } else {
                ZoneId zone = ZoneId.of(event.getTimeZone());
                start = date.atTime(source.getTime()).atZone(zone).toInstant();
                SourceDate until = event.getSourceEnd();
                end = until == null ? start : date(until, event.getSourceSystem())
                        .atTime(until.getTime()).atZone(zone).toInstant();
            }
            if (end.isBefore(start) || event.isAllDay() && end.equals(start)) {
                throw new DateTimeException("Invalid event duration");
            }
            return new EventOccurrenceResponse(event.getId(), event.getCalendar().getId(),
                    event.getTitle(), event.getDescription(), event.getLocation(), start, end,
                    event.isAllDay(), event.getSourceSystem(), new SourceDateDto(
                    source.getYear(), source.getMonth(), source.getDay(),
                    source.getTime() == null ? null : source.getTime().toString()));
        } catch (DateTimeException | NullPointerException error) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Stored event " + event.getId() + " has invalid date or time-zone fields.");
        }
    }

    private LocalDate date(SourceDate date, CalendarSystem system) {
        return switch (system) {
            case GREGORIAN -> LocalDate.of(date.getYear(), date.getMonth(), date.getDay());
            case HIJRI -> LocalDate.from(HijrahDate.of(date.getYear(), date.getMonth(), date.getDay()));
            case MALAYALAM -> throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Malayalam calendar conversion is not available yet.");
        };
    }
}
