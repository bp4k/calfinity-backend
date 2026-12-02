package net.bp4k.locationlens.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalTime;

import javax.sql.DataSource;

import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.Transactional;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.entity.SourceDate;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.enums.EventStatus;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:event-persistence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@Transactional
class EventRepositoryTest {

    @Autowired EventRepository events;
    @Autowired CalendarRepository calendars;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    static void useMigratedEventTable(@Autowired DataSource dataSource) {
        // Existing calendar tables are Hibernate-created in tests. Exercise the
        // actual V4 SQL for events instead of testing only Hibernate-generated DDL.
        new JdbcTemplate(dataSource).execute("DROP TABLE events");
        new ResourceDatabasePopulator(new ClassPathResource(
                "db/migration/V4__create_event_table.sql"), new ClassPathResource(
                "db/migration/V6__add_event_recurrence.sql")).execute(dataSource);
    }

    @Test
    void roundTripsTimedSourceDatesAndMetadata() {
        CalendarEntity calendar = calendar();
        EventEntity event = timedEvent(calendar);
        event.setDescription("Project discussion");
        event.setLocation("Library");
        event.setSourceSystem(CalendarSystem.HIJRI);
        event.setSourceStart(new SourceDate(1448, 6, 19, LocalTime.of(10, 0)));
        event.setSourceEnd(new SourceDate(1448, 6, 19, LocalTime.of(11, 0)));
        events.saveAndFlush(event);
        String id = event.getId();
        entityManager.clear();

        EventEntity stored = events.findById(id).orElseThrow();
        assertNotNull(stored.getId());
        assertEquals(calendar.getId(), stored.getCalendar().getId());
        assertEquals("creator", stored.getCreatedByUserId());
        assertEquals("Meeting", stored.getTitle());
        assertEquals("Project discussion", stored.getDescription());
        assertEquals("Library", stored.getLocation());
        assertFalse(stored.isAllDay());
        assertEquals("America/New_York", stored.getTimeZone());
        assertEquals(CalendarSystem.HIJRI, stored.getSourceSystem());
        assertEquals(1448, stored.getSourceStart().getYear());
        assertEquals(6, stored.getSourceStart().getMonth());
        assertEquals(19, stored.getSourceStart().getDay());
        assertEquals(LocalTime.of(10, 0), stored.getSourceStart().getTime());
        assertEquals(LocalTime.of(11, 0), stored.getSourceEnd().getTime());
        assertEquals(EventStatus.ACTIVE, stored.getStatus());
        assertEquals(0, stored.getVersion());
        assertNotNull(stored.getCreatedAt());
        assertEquals(stored.getCreatedAt(), stored.getUpdatedAt());
    }

    @Test
    void roundTripsAllDayEventWithoutEndOrTimeZone() {
        EventEntity event = new EventEntity(calendar(), "creator", "Holiday",
                true, null, CalendarSystem.MALAYALAM,
                new SourceDate(1202, 4, 14, null), null);
        events.saveAndFlush(event);
        entityManager.clear();
        EventEntity stored = events.findById(event.getId()).orElseThrow();
        assertTrue(stored.isAllDay());
        assertNull(stored.getTimeZone());
        assertNull(stored.getSourceStart().getTime());
        assertNull(stored.getSourceEnd());
        assertEquals(CalendarSystem.MALAYALAM, stored.getSourceSystem());
    }

    @Test
    void activeQueriesAreCalendarScopedAndExcludeDeletedEventsAndCalendars() {
        CalendarEntity first = calendar();
        CalendarEntity second = calendar();
        EventEntity visible = events.saveAndFlush(timedEvent(first));
        EventEntity deleted = timedEvent(first);
        deleted.setStatus(EventStatus.DELETED);
        events.saveAndFlush(deleted);
        events.saveAndFlush(timedEvent(second));

        assertEquals(java.util.List.of(visible.getId()), events
                .findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        first.getId(), EventStatus.ACTIVE)
                .stream().map(EventEntity::getId).toList());
        assertTrue(events.findByIdAndStatusAndCalendar_DeletedAtIsNull(
                deleted.getId(), EventStatus.ACTIVE).isEmpty());

        first.setDeletedAt(Instant.now());
        calendars.saveAndFlush(first);
        assertTrue(events
                .findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        first.getId(), EventStatus.ACTIVE).isEmpty());
        assertTrue(events.findByIdAndStatusAndCalendar_DeletedAtIsNull(
                visible.getId(), EventStatus.ACTIVE).isEmpty());
    }

    @Test
    void updatesIncrementVersionAndPreserveCreationMetadata() {
        EventEntity event = events.saveAndFlush(timedEvent(calendar()));
        Instant createdAt = event.getCreatedAt();
        long version = event.getVersion();
        event.setTitle("Updated meeting");
        events.flush();
        assertEquals(version + 1, event.getVersion());
        assertEquals(createdAt, event.getCreatedAt());
        assertFalse(event.getUpdatedAt().isBefore(createdAt));
    }

    @Test
    void rejectsStaleDetachedUpdates() {
        EventEntity stale = events.saveAndFlush(timedEvent(calendar()));
        entityManager.detach(stale);
        EventEntity current = events.findById(stale.getId()).orElseThrow();
        current.setTitle("Someone else's update");
        events.flush();
        stale.setTitle("Stale update");
        assertThrows(OptimisticLockException.class, () -> entityManager.merge(stale));
    }

    @Test
    void migrationRejectsBlankTitles() {
        EventEntity event = timedEvent(calendar());
        event.setTitle("   ");
        assertThrows(DataIntegrityViolationException.class, () -> events.saveAndFlush(event));
    }

    @Test
    void migrationRequiresTimeZoneForTimedEvents() {
        EventEntity event = timedEvent(calendar());
        event.setTimeZone(null);
        assertThrows(DataIntegrityViolationException.class, () -> events.saveAndFlush(event));
    }

    @Test
    void migrationRejectsTimeOnAllDayEvents() {
        EventEntity event = timedEvent(calendar());
        event.setAllDay(true);
        assertThrows(DataIntegrityViolationException.class, () -> events.saveAndFlush(event));
    }

    @Test
    void migrationRequiresExistingCalendar() {
        events.saveAndFlush(timedEvent(calendar()));
        assertThrows(DataIntegrityViolationException.class,
                () -> calendars.deleteAllInBatch());
    }

    @Test
    void migrationRejectsOutOfRangeSourceMonth() {
        EventEntity event = timedEvent(calendar());
        event.setSourceStart(new SourceDate(2026, 13, 1, LocalTime.of(10, 0)));
        assertThrows(DataIntegrityViolationException.class, () -> events.saveAndFlush(event));
    }

    @Test
    void migrationRejectsPartialEndDates() {
        EventEntity event = events.saveAndFlush(timedEvent(calendar()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE events SET source_end_month = NULL WHERE id = ?", event.getId()));
    }

    private CalendarEntity calendar() {
        return calendars.saveAndFlush(new CalendarEntity(
                "owner", "Calendar", CalendarType.GROUP, "#4285F4"));
    }

    private EventEntity timedEvent(CalendarEntity calendar) {
        return new EventEntity(calendar, "creator", "Meeting", false,
                "America/New_York", CalendarSystem.GREGORIAN,
                new SourceDate(2026, 11, 29, LocalTime.of(10, 0)),
                new SourceDate(2026, 11, 29, LocalTime.of(11, 0)));
    }
}
