package net.bp4k.locationlens.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.enums.CalendarType;

public interface CalendarRepository
        extends JpaRepository<CalendarEntity, String> {

    List<CalendarEntity> findAllByOwnerIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            String ownerId);

    Optional<CalendarEntity> findByIdAndDeletedAtIsNull(String id);

    boolean existsByOwnerIdAndTypeAndDeletedAtIsNull(
            String ownerId, CalendarType type);
}
