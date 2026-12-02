package net.bp4k.locationlens.service;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import net.bp4k.locationlens.calendar.GregorianRecurrence;
import net.bp4k.locationlens.dto.EventOccurrenceResponse;
import net.bp4k.locationlens.dto.RecurrencePreviewRequest;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.RecurrenceFrequency;

/**
 * Recurrence processing shared by preview, saved-event validation, and display.
 * This class deliberately depends on no repository, so a preview cannot
 * write anything.
 *
 * <p>Only the Gregorian calendar system is supported. The date expansion is
 * done by {@code GregorianRecurrence}. This class checks the request, applies
 * the time zone and the event's length, and builds the responses.
 */
@Service
public class RecurrenceService {

    /** HH:mm or HH:mm:ss, 24-hour. */
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm[:ss]");

    private final int maxOccurrences;

    /**
     * @param maxOccurrences most occurrences one preview may produce, from
     *                       {@code net.bp4k.locationlens.recurrence.max-occurrences}
     *                       (environment variable
     *                       {@code RECURRENCE_MAX_OCCURRENCES}); 500 by
     *                       default
     */
    public RecurrenceService(
            @Value("${net.bp4k.locationlens.recurrence.max-occurrences:500}")
            int maxOccurrences) {
        this.maxOccurrences = maxOccurrences;
    }

    /**
     * Expands a recurrence rule into its occurrences, without saving
     * anything.
     *
     * <p>{@code sourceStart} and {@code sourceEnd} are the start and end of
     * the <b>first</b> occurrence. Every occurrence lasts as long as the
     * first: the same local clock time for timed events, and the same number
     * of days for all-day events. Timed occurrences keep their local start
     * time across daylight-saving changes. A local time that does not exist
     * because of daylight saving is moved forward to the first valid time.
     * All-day occurrences use floating UTC-midnight dates with an exclusive end,
     * matching persisted events. An equal start/end previews one day.
     *
     * <p>The event fields that only a saved event has ({@code eventId},
     * {@code calendarId}, {@code title}, {@code description},
     * {@code location}) are null in every response.
     *
     * <p>Checks run in this order:
     * <ol>
     *   <li>401 when {@code userId} is null or blank</li>
     *   <li>400 when the request, {@code timeZone}, {@code sourceSystem},
     *       {@code sourceStart} or {@code sourceEnd} is missing</li>
     *   <li>400 when {@code sourceSystem} is not {@code GREGORIAN} ("not
     *       supported yet")</li>
     *   <li>400 when {@code timeZone} is not a valid zone ID</li>
     *   <li>400 when a date is not a real date, or a time is missing (for a
     *       timed event) or not {@code HH:mm[:ss]}</li>
     *   <li>400 when {@code sourceEnd} is before {@code sourceStart}</li>
     *   <li>400 when the rule is invalid: no frequency; {@code interval}
     *       below 1; {@code occurrenceCount} below 1; {@code daysOfWeek}
     *       missing for {@code SELECTED_DAYS}, given for any other frequency,
     *       or not containing the start's weekday; or neither
     *       {@code occurrenceCount} nor {@code endDate} given</li>
     *   <li>400 when {@code endDate} is before the start date</li>
     *   <li>400 when the rule would produce more than the configured maximum
     *       number of occurrences</li>
     * </ol>
     *
     * @param userId  the authenticated caller's subject; any signed-in user
     *                may preview
     * @param request the event's first occurrence and recurrence rule
     * @return the occurrences in order; one when {@code recurrence} is null
     * @throws org.springframework.web.server.ResponseStatusException with the
     *         statuses listed above
     */
    public List<EventOccurrenceResponse> previewRecurrence(
            String userId, RecurrencePreviewRequest request) {
        // RS1: A = userId == null, B = userId.isBlank()
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated user is required");
        }
        // RS2: A = request == null, B = timeZone == null,
        //      C = sourceSystem == null, D = sourceStart == null,
        //      E = sourceEnd == null
        if (request == null || request.timeZone() == null
                || request.sourceSystem() == null
                || request.sourceStart() == null
                || request.sourceEnd() == null) {
            throw badRequest("timeZone, sourceSystem, sourceStart and "
                    + "sourceEnd are required");
        }
        // RS3: sourceSystem != GREGORIAN (single condition)
        if (request.sourceSystem() != CalendarSystem.GREGORIAN) {
            throw badRequest("Calendar system " + request.sourceSystem()
                    + " is not supported yet; only GREGORIAN is");
        }
        ZoneId zone = parseZone(request.timeZone());

        // sourceStart and sourceEnd describe the FIRST occurrence only.
        LocalDate startDate = toDate(request.sourceStart());
        LocalDate endDate = toDate(request.sourceEnd());
        // All-day events ignore times entirely.
        // RS5: allDay (single condition; the same one in both ternaries)
        LocalTime startTime = request.allDay()
                ? LocalTime.MIDNIGHT : parseTime(request.sourceStart());
        LocalTime endTime = request.allDay()
                ? LocalTime.MIDNIGHT : parseTime(request.sourceEnd());
        LocalDateTime firstStart = startDate.atTime(startTime);
        LocalDateTime firstEnd = endDate.atTime(endTime);
        // RS6: firstEnd.isBefore(firstStart) (single condition; equal is
        // allowed, so a zero-length event is valid)
        if (firstEnd.isBefore(firstStart)) {
            throw badRequest("sourceEnd must not be before sourceStart");
        }

        List<LocalDate> dates = expandDates(startDate, request.recurrence());

        List<EventOccurrenceResponse> occurrences = new ArrayList<>();
        for (LocalDate date : dates) {
            // RS7: allDay (single condition)
            occurrences.add(request.allDay()
                    ? allDayOccurrence(date, startDate, endDate, zone)
                    : timedOccurrence(date, firstStart, firstEnd,
                            request.sourceStart().time(), zone));
        }
        return List.copyOf(occurrences);
    }

    /**
     * Occurrence start dates. A null rule is a single occurrence. The 400
     * checks here mirror GregorianRecurrence's own argument checks, so that
     * a client error is reported as 400 rather than reaching that class.
     */
    public List<LocalDate> expandDates(LocalDate start, RecurrenceRuleDto rule) {
        // RS8: rule == null (single condition)
        if (rule == null) {
            return List.of(start);
        }
        // RS9: frequency == null (single condition)
        if (rule.frequency() == null) {
            throw badRequest("recurrence.frequency is required");
        }
        // RS10: interval < 1 (single condition)
        if (rule.interval() < 1) {
            throw badRequest("recurrence.interval must be at least 1");
        }
        Integer count = rule.occurrenceCount();
        // RS11: A = count != null, B = count < 1
        if (count != null && count < 1) {
            throw badRequest("recurrence.occurrenceCount must be at least 1");
        }
        Set<DayOfWeek> days = rule.daysOfWeek();
        // RS12: A = days != null, B = !days.isEmpty()
        boolean hasDays = days != null && !days.isEmpty();
        if (hasDays && days.stream().anyMatch(java.util.Objects::isNull)) {
            throw badRequest("daysOfWeek cannot contain null");
        }
        // RS13: frequency == SELECTED_DAYS (single condition)
        if (rule.frequency() == RecurrenceFrequency.SELECTED_DAYS) {
            // RS14: A = !hasDays, B = !days.contains(start's weekday)
            if (!hasDays || !days.contains(start.getDayOfWeek())) {
                throw badRequest("SELECTED_DAYS needs daysOfWeek, including "
                        + "the weekday of sourceStart");
            }
        // RS15: hasDays (single condition)
        } else if (hasDays) {
            throw badRequest("daysOfWeek is only allowed with SELECTED_DAYS");
        }
        // RS16: A = count == null, B = endDate == null
        if (count == null && rule.endDate() == null) {
            throw badRequest("recurrence needs occurrenceCount or endDate");
        }
        // endDate is a date only; its time is ignored.
        // RS17: endDate == null (single condition)
        LocalDate until = rule.endDate() == null ? null : toDate(rule.endDate());
        // RS18: A = until != null, B = until.isBefore(start)
        if (until != null && until.isBefore(start)) {
            throw badRequest("recurrence.endDate must not be before sourceStart");
        }
        // RS19: A = count != null, B = count > maxOccurrences
        if (count != null && count > maxOccurrences) {
            throw tooMany();
        }

        // Ask for one more than allowed, so too many can be detected.
        List<LocalDate> dates = GregorianRecurrence.dates(start,
                rule.frequency(), rule.interval(), days, count, until,
                maxOccurrences + 1);
        // RS20: dates.size() > maxOccurrences (single condition; only an
        // endDate rule can reach it, since RS19 already caps the count)
        if (dates.size() > maxOccurrences) {
            throw tooMany();
        }
        return dates;
    }

    /**
     * All-day: floating UTC-midnight dates with an exclusive end.
     * It spans as many days as the first occurrence, with a minimum of one day.
     */
    private static EventOccurrenceResponse allDayOccurrence(LocalDate date,
            LocalDate firstStart, LocalDate firstEnd, ZoneId zone) {
        long days = Math.max(1, ChronoUnit.DAYS.between(firstStart, firstEnd));
        Instant start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = date.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant();
        return occurrence(start, end, true, new SourceDateDto(
                date.getYear(), date.getMonthValue(), date.getDayOfMonth(), null));
    }

    /**
     * Timed: starts at the first occurrence's local time on this date, and
     * lasts the same local clock time as the first occurrence. atZone moves
     * a local time that does not exist because of daylight saving forward.
     */
    private static EventOccurrenceResponse timedOccurrence(LocalDate date,
            LocalDateTime firstStart, LocalDateTime firstEnd, String time,
            ZoneId zone) {
        LocalDateTime localStart = date.atTime(firstStart.toLocalTime());
        LocalDateTime localEnd =
                localStart.plus(Duration.between(firstStart, firstEnd));
        var zonedStart = localStart.atZone(zone);
        localEnd = localEnd.plus(Duration.between(localStart, zonedStart.toLocalDateTime()));
        return occurrence(zonedStart.toInstant(),
                localEnd.atZone(zone).toInstant(), false, new SourceDateDto(
                        date.getYear(), date.getMonthValue(),
                        date.getDayOfMonth(), time));
    }

    /** A preview occurrence: no saved event, so the event fields are null. */
    private static EventOccurrenceResponse occurrence(Instant start,
            Instant end, boolean allDay, SourceDateDto sourceDate) {
        return new EventOccurrenceResponse(null, null, null, null, null,
                start, end, allDay, CalendarSystem.GREGORIAN, sourceDate);
    }

    // RS4: ZoneId.of throws (the catch is the "invalid" outcome)
    private static ZoneId parseZone(String timeZone) {
        try {
            return ZoneId.of(timeZone);
        } catch (DateTimeException exception) {
            throw badRequest("Unknown timeZone: " + timeZone);
        }
    }

    // RS23: LocalDate.of throws (the catch is the "invalid" outcome)
    private static LocalDate toDate(SourceDateDto date) {
        try {
            return LocalDate.of(date.year(), date.month(), date.day());
        } catch (DateTimeException exception) {
            throw badRequest("Not a valid date: " + date.year() + "-"
                    + date.month() + "-" + date.day());
        }
    }

    private static LocalTime parseTime(SourceDateDto date) {
        // RS21: time == null (single condition)
        if (date.time() == null) {
            throw badRequest("time is required for an event that is not all-day");
        }
        // RS22: LocalTime.parse throws (the catch is the "invalid" outcome)
        try {
            return LocalTime.parse(date.time(), TIME);
        } catch (DateTimeParseException exception) {
            throw badRequest("time must be HH:mm or HH:mm:ss: " + date.time());
        }
    }

    private ResponseStatusException tooMany() {
        return badRequest("The recurrence would produce more than "
                + maxOccurrences + " occurrences");
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
