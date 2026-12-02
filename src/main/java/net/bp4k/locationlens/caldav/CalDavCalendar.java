package net.bp4k.locationlens.caldav;

import java.io.StringReader;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;
import java.util.stream.Collectors;
import net.fortuna.ical4j.data.CalendarBuilder;
import net.fortuna.ical4j.model.Property;
import net.fortuna.ical4j.model.PropertyList;
import net.fortuna.ical4j.model.component.VEvent;
import net.bp4k.locationlens.calendar.ICalendarWriter;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.enums.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** iCalendar boundary adapter. The event service remains the authority for valid saved events. */
public final class CalDavCalendar {
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss").withResolverStyle(ResolverStyle.STRICT);
    private static final List<String> DAYS = List.of("MO", "TU", "WE", "TH", "FR", "SA", "SU");
    private static final Set<String> OWNED = Set.of("UID", "DTSTART", "DTEND", "DURATION", "SUMMARY", "DESCRIPTION", "LOCATION", "RRULE", "RDATE", "DTSTAMP", "LAST-MODIFIED", "SEQUENCE");
    public record Parsed(String uid, CreateEventRequest event, String data) { }
    private CalDavCalendar() { }

    static net.fortuna.ical4j.model.Calendar calendar(String data) {
        try { return new CalendarBuilder().build(new StringReader(data)); }
        catch (Exception error) { throw invalid("Provide valid iCalendar data."); }
    }
    public static Parsed parse(String calendarId, String body) {
        var calendar = calendar(body);
        List<VEvent> events = calendar.getComponents("VEVENT");
        if (events.size() != 1 || calendar.getComponents().stream().anyMatch(c -> !Set.of("VEVENT", "VTIMEZONE").contains(c.getName()))
                || calendar.getProperty("METHOD").isPresent()) throw invalid("One VEVENT per resource is required; scheduling is not supported.");
        VEvent event = events.getFirst();
        for (String name : OWNED) if (event.getProperties(name).size() > 1) throw invalid("Duplicate " + name);
        for (String name : List.of("RECURRENCE-ID", "RDATE", "EXDATE", "EXRULE")) {
            if (event.getProperty(name).isPresent()) throw invalid("Recurrence exceptions are not supported; edit the whole series.");
        }
        String uid = value(event, "UID");
        if (uid == null || uid.isBlank() || uid.length() > 255) throw invalid("A UID of 1-255 characters is required.");
        Property start = event.getProperty("DTSTART").orElseThrow(() -> invalid("DTSTART is required."));
        boolean allDay = start.getValue().matches("[0-9]{8}");
        String zone = start.getParameter("TZID").map(p -> p.getValue()).orElse("UTC");
        try {
            ZoneId.of(zone);
            SourceDateDto from = source(start, allDay, zone);
            Property end = event.getProperty("DTEND").orElse(null);
            Property duration = event.getProperty("DURATION").orElse(null);
            if (end != null && duration != null) throw invalid("Use DTEND or DURATION, not both.");
            SourceDateDto to = end == null ? null : source(end, allDay, zone);
            if (duration != null) {
                Duration length = duration.getValue().matches("P[0-9]+W")
                        ? Duration.ofDays(Math.multiplyExact(Long.parseLong(duration.getValue().substring(1, duration.getValue().length() - 1)), 7))
                        : Duration.parse(duration.getValue());
                if (length.isNegative() || length.isZero() || allDay && length.getSeconds() % 86400 != 0) throw invalid("Invalid duration.");
                LocalDateTime until = local(from, allDay).plus(length);
                to = dto(until, allDay);
            }
            if ("CANCELLED".equals(value(event, "STATUS"))) throw invalid("Delete a cancelled event with DELETE.");
            return new Parsed(uid, new CreateEventRequest(calendarId, value(event, "SUMMARY"), value(event, "DESCRIPTION"),
                    value(event, "LOCATION"), allDay, allDay ? null : zone, CalendarSystem.GREGORIAN,
                    from, to, rule(value(event, "RRULE"), from, allDay, zone)), calendar.toString());
        } catch (DateTimeException | ArithmeticException | IllegalArgumentException error) {
            throw invalid("Unsupported date, time zone, duration or recurrence: " + error.getMessage());
        }
    }
    private static String value(VEvent event, String name) { return event.getProperty(name).map(Property::getValue).orElse(null); }
    private static SourceDateDto source(Property property, boolean allDay, String zone) {
        String text = property.getValue();
        if (allDay) {
            LocalDate day = LocalDate.parse(text, DATE);
            return new SourceDateDto(day.getYear(), day.getMonthValue(), day.getDayOfMonth(), null);
        }
        if (text.length() != 15 && !(text.length() == 16 && text.endsWith("Z"))) throw invalid("Use DATE or DATE-TIME values with seconds.");
        LocalDateTime time = LocalDateTime.parse(text.substring(0, 15), TIME);
        String ownZone = text.endsWith("Z") ? "UTC" : property.getParameter("TZID").map(p -> p.getValue()).orElse(zone);
        if (!ownZone.equals(zone)) time = time.atZone(ZoneId.of(ownZone)).withZoneSameInstant(ZoneId.of(zone)).toLocalDateTime();
        return dto(time, false);
    }
    private static SourceDateDto dto(LocalDateTime date, boolean allDay) {
        return new SourceDateDto(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), allDay ? null : date.toLocalTime().toString());
    }
    private static LocalDateTime local(SourceDateDto date, boolean allDay) {
        return LocalDate.of(date.year(), date.month(), date.day()).atTime(allDay ? LocalTime.MIDNIGHT : LocalTime.parse(date.time()));
    }
    private static RecurrenceRuleDto rule(String text, SourceDateDto start, boolean allDay, String zone) {
        if (text == null) return null;
        Map<String, String> parts = new LinkedHashMap<>();
        for (String part : text.split(";")) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2 || parts.put(pair[0], pair[1]) != null) throw invalid("Invalid RRULE.");
        }
        if (!Set.of("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "WKST").containsAll(parts.keySet())) throw invalid("Unsupported RRULE selector.");
        RecurrenceFrequency frequency = RecurrenceFrequency.valueOf(parts.getOrDefault("FREQ", ""));
        Set<DayOfWeek> days = null;
        if (parts.containsKey("BYDAY")) {
            if (frequency != RecurrenceFrequency.WEEKLY) throw invalid("BYDAY is supported for weekly rules only.");
            days = Arrays.stream(parts.get("BYDAY").split(",")).map(day -> {
                int index = DAYS.indexOf(day);
                if (index < 0) throw invalid("Unsupported weekday selector.");
                return DayOfWeek.of(index + 1);
            }).collect(Collectors.toCollection(LinkedHashSet::new));
            frequency = RecurrenceFrequency.SELECTED_DAYS;
        }
        if (parts.containsKey("WKST") && !parts.get("WKST").equals("MO") && frequency == RecurrenceFrequency.SELECTED_DAYS
                && !parts.getOrDefault("INTERVAL", "1").equals("1")) throw invalid("Selected-weekday intervals require WKST=MO.");
        if (parts.containsKey("BYMONTHDAY") && (frequency != RecurrenceFrequency.MONTHLY || !parts.get("BYMONTHDAY").equals(String.valueOf(start.day())))) throw invalid("Monthly recurrence must use the starting day.");
        SourceDateDto end = null;
        if (parts.containsKey("UNTIL")) {
            String until = parts.get("UNTIL");
            LocalDate day;
            if (until.length() == 8) day = LocalDate.parse(until, DATE);
            else {
                if (!until.matches("[0-9]{8}T[0-9]{6}Z?")) throw invalid("Invalid UNTIL date-time.");
                LocalDateTime limit = LocalDateTime.parse(until.substring(0, 15), TIME);
                var cutoff = until.endsWith("Z") ? limit.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.of(zone)) : limit.atZone(ZoneId.of(zone));
                day = cutoff.toLocalDate();
                if (!allDay && day.atTime(LocalTime.parse(start.time())).atZone(ZoneId.of(zone)).toInstant().isAfter(cutoff.toInstant())) day = day.minusDays(1);
            }
            end = new SourceDateDto(day.getYear(), day.getMonthValue(), day.getDayOfMonth(), null);
        }
        return new RecurrenceRuleDto(frequency, Integer.parseInt(parts.getOrDefault("INTERVAL", "1")), days,
                parts.containsKey("COUNT") ? Integer.valueOf(parts.get("COUNT")) : null, end);
    }

    public static String write(EventResponse event, String uid, Instant updatedAt, String previous) {
        return writeProjected(event, uid, updatedAt, previous, List.of());
    }

    /** Finite converted source-calendar series use explicit Gregorian dates, not a Gregorian RRULE. */
    public static String writeProjected(EventResponse event, String uid, Instant updatedAt, String previous,
            List<SourceDateDto> extraDates) {
        if (event.sourceSystem() != CalendarSystem.GREGORIAN) throw invalid("This source calendar cannot be edited through CalDAV yet.");
        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR"); line(out, "VERSION:2.0"); line(out, "PRODID:-//Calfinity//CalDAV//EN");
        line(out, "BEGIN:VEVENT"); line(out, "UID:" + ICalendarWriter.escape(uid));
        String stamp = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(updatedAt);
        line(out, "DTSTAMP:" + stamp); line(out, "LAST-MODIFIED:" + stamp); line(out, "SEQUENCE:" + event.version());
        dateLine(out, "DTSTART", event.sourceStart(), event.allDay(), event.timeZone());
        if (event.sourceEnd() != null) dateLine(out, "DTEND", event.sourceEnd(), event.allDay(), event.timeZone());
        line(out, "SUMMARY:" + ICalendarWriter.escape(event.title()));
        if (event.description() != null) line(out, "DESCRIPTION:" + ICalendarWriter.escape(event.description()));
        if (event.location() != null) line(out, "LOCATION:" + ICalendarWriter.escape(event.location()));
        RecurrenceRuleDto rule = event.recurrence();
        if (rule != null) {
            String frequency = rule.frequency() == RecurrenceFrequency.SELECTED_DAYS ? "WEEKLY" : rule.frequency().name();
            String repeat = "RRULE:FREQ=" + frequency + ";INTERVAL=" + rule.interval();
            if (rule.daysOfWeek() != null && !rule.daysOfWeek().isEmpty()) repeat += ";BYDAY=" + rule.daysOfWeek().stream().sorted().map(day -> DAYS.get(day.getValue()-1)).collect(Collectors.joining(",")) + ";WKST=MO";
            // RFC 5545 forbids COUNT and UNTIL together. Compute the effective last date when both are saved.
            if (rule.occurrenceCount() != null && rule.endDate() == null) repeat += ";COUNT=" + rule.occurrenceCount();
            else {
                SourceDateDto end = rule.endDate();
                LocalDate until = LocalDate.of(end.year(), end.month(), end.day());
                if (rule.occurrenceCount() != null) {
                    var dates = net.bp4k.locationlens.calendar.GregorianRecurrence.dates(
                            local(event.sourceStart(), event.allDay()).toLocalDate(), rule.frequency(), rule.interval(), rule.daysOfWeek(), rule.occurrenceCount(), until, 501);
                    until = dates.getLast();
                }
                repeat += ";UNTIL=" + (event.allDay() ? DATE.format(until) : DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
                        .format(until.atTime(LocalTime.parse(event.sourceStart().time())).atZone(ZoneId.of(event.timeZone())).toInstant()));
            }
            line(out, repeat);
        }
        for (SourceDateDto date : extraDates) dateLine(out, "RDATE", date, event.allDay(), event.timeZone());
        line(out, "END:VEVENT"); line(out, "END:VCALENDAR");
        if (previous == null) return out.toString();
        var original = calendar(previous);
        VEvent target = original.<VEvent>getComponents("VEVENT").getFirst();
        VEvent replacement = calendar(out.toString()).<VEvent>getComponents("VEVENT").getFirst();
        List<Property> properties = new ArrayList<>(target.getProperties());
        properties.removeIf(property -> OWNED.contains(property.getName()));
        properties.addAll(replacement.getProperties());
        target.setPropertyList(new PropertyList(properties));
        return original.toString();
    }
    private static void dateLine(StringBuilder out, String name, SourceDateDto value, boolean allDay, String zone) {
        String date = DATE.format(LocalDate.of(value.year(), value.month(), value.day()));
        String parameter = allDay ? ";VALUE=DATE:" : (zone.equals("UTC") || zone.equals("Z") ? ":" : ";TZID=" + zone + ":");
        String suffix = allDay ? "" : "T" + DateTimeFormatter.ofPattern("HHmmss").format(LocalTime.parse(value.time())) + (zone.equals("UTC") || zone.equals("Z") ? "Z" : "");
        line(out, name + parameter + date + suffix);
    }
    private static void line(StringBuilder out, String value) { ICalendarWriter.line(out, value); }
    public static ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message); }
}
