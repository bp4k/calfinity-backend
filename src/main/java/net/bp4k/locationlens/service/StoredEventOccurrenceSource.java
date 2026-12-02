package net.bp4k.locationlens.service;

import java.time.*;
import java.time.chrono.HijrahDate;
import java.util.List;
import java.time.temporal.ChronoUnit;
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

/** Projects the currently persisted events and recurring series into Gregorian display dates. */
@Service
public class StoredEventOccurrenceSource implements EventOccurrenceSource {
    private final EventRepository events;
    private final RecurrenceService recurrence;

    public StoredEventOccurrenceSource(EventRepository events, RecurrenceService recurrence) {
        this.events = events;
        this.recurrence = recurrence;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventOccurrenceResponse> findOccurrences(String calendarId, Instant start, Instant end) {
        return events.findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        calendarId, EventStatus.ACTIVE).stream()
                .flatMap(event -> occurrences(event).stream())
                .filter(event -> event.gregorianStart().isBefore(end)
                        && (event.gregorianEnd().isAfter(start)
                        || event.gregorianStart().equals(event.gregorianEnd())
                        && !event.gregorianStart().isBefore(start)))
                .toList();
    }

    private List<EventOccurrenceResponse> occurrences(EventEntity event) {
        if (event.getRecurrence() == null) return List.of(toOccurrence(event, null));
        try {
            if (event.getSourceSystem() != CalendarSystem.GREGORIAN) {
                throw new DateTimeException("Recurring source calendar is not supported yet");
            }
            return recurrence.expandDates(date(event.getSourceStart(), event.getSourceSystem()), event.getRecurrence())
                    .stream().map(day -> toOccurrence(event, day)).toList();
        } catch (DateTimeException | ResponseStatusException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Stored event has invalid recurrence.");
        }
    }

    private EventOccurrenceResponse toOccurrence(EventEntity event, LocalDate occurrenceDate) {
        try {
            SourceDate source = event.getSourceStart();
            LocalDate originalDate = date(source, event.getSourceSystem());
            LocalDate date = occurrenceDate == null ? originalDate : occurrenceDate;
            long shift = ChronoUnit.DAYS.between(originalDate, date);
            Instant start;
            Instant end;
            if (event.isAllDay()) {
                start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
                LocalDate endDate = event.getSourceEnd() == null ? date.plusDays(1)
                        : date(event.getSourceEnd(), event.getSourceSystem()).plusDays(shift);
                end = endDate.atStartOfDay(ZoneOffset.UTC).toInstant();
            } else {
                ZoneId zone = ZoneId.of(event.getTimeZone());
                LocalDateTime localStart = date.atTime(source.getTime());
                var zonedStart = localStart.atZone(zone);
                start = zonedStart.toInstant();
                Duration gap = Duration.between(localStart, zonedStart.toLocalDateTime());
                SourceDate until = event.getSourceEnd();
                end = until == null ? start : date(until, event.getSourceSystem()).plusDays(shift)
                        .atTime(until.getTime()).plus(gap).atZone(zone).toInstant();
            }
            if (end.isBefore(start) || event.isAllDay() && end.equals(start)) {
                throw new DateTimeException("Invalid event duration");
            }
            return new EventOccurrenceResponse(event.getId(), event.getCalendar().getId(),
                    event.getTitle(), event.getDescription(), event.getLocation(), start, end,
                    event.isAllDay(), event.getSourceSystem(), new SourceDateDto(
                    occurrenceDate == null ? source.getYear() : date.getYear(),
                    occurrenceDate == null ? source.getMonth() : date.getMonthValue(),
                    occurrenceDate == null ? source.getDay() : date.getDayOfMonth(),
                    source.getTime() == null ? null : source.getTime().toString()), event.getRecurrence() != null);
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
