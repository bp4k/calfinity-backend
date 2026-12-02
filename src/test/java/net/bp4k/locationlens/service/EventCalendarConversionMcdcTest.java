package net.bp4k.locationlens.service;

import net.bp4k.locationlens.calendar.GregorianConverter;
import net.bp4k.locationlens.calendar.HijriConverter;
import net.bp4k.locationlens.calendar.MalayalamConverter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.bp4k.locationlens.calendar.GregorianConverter;
import net.bp4k.locationlens.calendar.HijriConverter;
import net.bp4k.locationlens.calendar.MalayalamConverter;
import net.bp4k.locationlens.dto.CreateEventRequest;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import net.bp4k.locationlens.dto.SourceDateDto;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.RecurrenceFrequency;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.EventRepository;

/**
 * White-box MC/DC tests for the changed decisions in event conversion.
 *
 * <p>Each test uses the all-true row as its baseline. Each following row
 * changes one condition; a dash denotes a short-circuited condition.
 *
 * <pre>
 * EC1: R &amp;&amp; S &amp;&amp; N      TTT -> recurrence error; F--, TF-, TTF -> no recurrence error
 * EC2: S &amp;&amp; E &amp;&amp; A &amp;&amp; D TTTT -> end error; F---, TF--, TTF-, TTTF -> no end error
 * EC3: T &amp;&amp; Z            TT -> offset checked; F-, TF -> offset not checked
 * EC4: S &amp;&amp; E &amp;&amp; V &amp;&amp; D TTTT -> end error; F---, TF--, TTF-, TTTF -> no end error
 * EC5: G &amp;&amp; (L || H)     TT- -> range error; F--, TFF -> no range error;
 *                            TFT -> range error (pairs for G, L and H)
 * EC6: D &amp;&amp; O            TT -> offset error; F-, TF -> no offset error
 * </pre>
 *
 * <p>Null-dependent operands are masked when their guard is false; the
 * tests assert both the decision-specific error and any separate guard error.
 */
class EventCalendarConversionMcdcTest {
    private static final SourceDateDto HIJRI_DAY = new SourceDateDto(1445, 9, 1, null);
    private static final RecurrenceRuleDto RULE = new RecurrenceRuleDto(
            RecurrenceFrequency.DAILY, 1, null, 1, null);
    private EventService service;

    @BeforeEach
    void setUp() {
        EventRepository events = mock(EventRepository.class);
        CalendarRepository calendars = mock(CalendarRepository.class);
        CalendarPermissionService permissions = mock(CalendarPermissionService.class);
        CalendarEntity calendar = mock(CalendarEntity.class);
        when(calendar.getId()).thenReturn("calendar");
        when(calendars.findByIdAndDeletedAtIsNull("calendar")).thenReturn(Optional.of(calendar));
        when(events.saveAndFlush(any(EventEntity.class))).thenAnswer(call -> call.getArgument(0));
        var conversion = new CalendarConversionService(
                List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter()));
        service = new EventService(events, calendars, permissions, new RecurrenceService(500, new CalendarConversionService(java.util.List.of(new GregorianConverter(), new HijriConverter(), new MalayalamConverter()))), conversion);
    }

    private CreateEventRequest event(CalendarSystem system, SourceDateDto start, SourceDateDto end,
            boolean allDay, String zone, String title, RecurrenceRuleDto recurrence) {
        return new CreateEventRequest("calendar", title, null, null, allDay, zone,
                system, start, end, recurrence);
    }

    private Map<String, String> errors(CreateEventRequest event) {
        return assertThrows(EventService.InvalidEventException.class,
                () -> service.createEvent("owner", event)).getFieldErrors();
    }

    @Test
    void sourceCalendarRecurrenceNowUsesTheConversionStrategies() {
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.HIJRI, HIJRI_DAY, null, true, null, "Event", RULE)));
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.HIJRI, HIJRI_DAY, null, true, null, "Event", null)));
        var missingSystem = errors(event(null, HIJRI_DAY, null, true, null, "Event", RULE));
        assertTrue(missingSystem.containsKey("sourceSystem"));
        assertFalse(missingSystem.containsKey("recurrence"));
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.GREGORIAN, HIJRI_DAY, null, true, null, "Event", RULE)));
    }

    @Test
    void ec2_allDayEndGuardEachConditionIndependentlyChangesItsOutcome() {
        // S=E=A=D=T; compare missing start, missing end, timed, and later end.
        var sameDay = event(CalendarSystem.HIJRI, HIJRI_DAY, HIJRI_DAY, true, null, "Event", null);
        assertTrue(errors(sameDay).containsKey("sourceEnd"));
        var missingStart = errors(event(CalendarSystem.HIJRI, null, HIJRI_DAY, true, null, "Event", null));
        assertTrue(missingStart.containsKey("sourceStart"));
        assertFalse(missingStart.containsKey("sourceEnd"));
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.HIJRI, HIJRI_DAY, null, true, null, "Event", null)));
        assertDoesNotThrow(() -> service.createEvent("owner", event(CalendarSystem.HIJRI,
                new SourceDateDto(1445, 9, 1, "09:00"), new SourceDateDto(1445, 9, 1, "10:00"),
                false, "UTC", "Event", null)));
        assertDoesNotThrow(() -> service.createEvent("owner", event(CalendarSystem.HIJRI,
                HIJRI_DAY, new SourceDateDto(1445, 9, 2, null), true, null, "Event", null)));
    }

    @Test
    void ec3AndEc6_gateDstValidationOnTimedZoneAndDate() {
        // T=Z=D=O=T: the converted date is the New York spring DST gap.
        var gap = new SourceDateDto(1445, 8, 29, "02:30");
        assertTrue(errors(event(CalendarSystem.HIJRI, gap, null, false,
                "America/New_York", "Event", null)).containsKey("sourceStart"));
        // T=F: same source day is valid as an all-day event.
        assertDoesNotThrow(() -> service.createEvent("owner", event(CalendarSystem.HIJRI,
                new SourceDateDto(1445, 8, 29, null), null, true, null, "Event", null)));
        // Z=F: zone error is reported, without evaluating the gap.
        var noZone = errors(event(CalendarSystem.HIJRI, gap, null, false, null, "Event", null));
        assertTrue(noZone.containsKey("timeZone"));
        assertFalse(noZone.containsKey("sourceStart"));
        // O=F: a valid local time is accepted; D=F: a missing end is safely skipped.
        assertDoesNotThrow(() -> service.createEvent("owner", event(CalendarSystem.HIJRI,
                new SourceDateDto(1445, 8, 29, "03:30"), null,
                false, "America/New_York", "Event", null)));
        var noStart = errors(event(CalendarSystem.HIJRI, null, null,
                false, "America/New_York", "Event", null));
        assertTrue(noStart.containsKey("sourceStart"));
        assertFalse(noStart.containsKey("sourceEnd"));
    }

    @Test
    void ec4_timedEndGuardEachConditionIndependentlyChangesItsOutcome() {
        SourceDateDto start = new SourceDateDto(1445, 9, 1, "09:00");
        SourceDateDto later = new SourceDateDto(1445, 9, 1, "10:00");
        // S=E=V=D=T: equal instants produce the sourceEnd error.
        assertTrue(errors(event(CalendarSystem.HIJRI, start, start, false, "UTC", "Event", null))
                .containsKey("sourceEnd"));
        var missingStart = errors(event(CalendarSystem.HIJRI, null, start, false, "UTC", "Event", null));
        assertTrue(missingStart.containsKey("sourceStart"));
        assertFalse(missingStart.containsKey("sourceEnd"));
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.HIJRI, start, null, false, "UTC", "Event", null)));
        var priorError = errors(event(CalendarSystem.HIJRI, start, start, false, "UTC", "", null));
        assertTrue(priorError.containsKey("title"));
        assertFalse(priorError.containsKey("sourceEnd"));
        assertDoesNotThrow(() -> service.createEvent("owner",
                event(CalendarSystem.HIJRI, start, later, false, "UTC", "Event", null)));
    }

    @Test
    void ec5_gregorianYearBoundsEachConditionIndependentlyChangesItsOutcome() {
        // G=T L=T H=F is compared with G=F L=T, G=T L=F H=F and G=T L=F H=T.
        var below = new SourceDateDto(0, 1, 1, null);
        var above = new SourceDateDto(10000, 1, 1, null);
        assertTrue(errors(event(CalendarSystem.GREGORIAN, below, null, true, null, "Event", null))
                .get("sourceStart").contains("Year out of range"));
        assertTrue(errors(event(CalendarSystem.GREGORIAN, above, null, true, null, "Event", null))
                .get("sourceStart").contains("Year out of range"));
        assertDoesNotThrow(() -> service.createEvent("owner", event(CalendarSystem.GREGORIAN,
                new SourceDateDto(2024, 1, 1, null), null, true, null, "Event", null)));
        String hijriError = errors(event(CalendarSystem.HIJRI, below, null, true, null, "Event", null))
                .get("sourceStart");
        assertTrue(hijriError.contains("Umm al-Qura"));
        assertFalse(hijriError.contains("Year out of range"));
    }
}
