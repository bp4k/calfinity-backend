package net.bp4k.locationlens.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.enums.EventStatus;

/** Persistence only: callers must authorize calendar access before using these queries. */
public interface EventRepository extends JpaRepository<EventEntity, String> {

    List<EventEntity> findAllByCalendar_IdAndStatusAndCalendar_DeletedAtIsNullOrderByCreatedAtAscIdAsc(
            String calendarId, EventStatus status);

    Optional<EventEntity> findByIdAndStatusAndCalendar_DeletedAtIsNull(
            String id, EventStatus status);
}
