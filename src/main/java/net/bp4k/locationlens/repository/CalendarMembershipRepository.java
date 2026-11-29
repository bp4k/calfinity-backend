package net.bp4k.locationlens.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import net.bp4k.locationlens.entity.CalendarMembershipEntity;

public interface CalendarMembershipRepository
        extends JpaRepository<CalendarMembershipEntity, String> {

    @EntityGraph(attributePaths = "calendar")
    List<CalendarMembershipEntity>
            findAllByUserIdAndDeletedAtIsNullOrderByCreatedAtAsc(
                    String userId);

    // At most one row can match: the table has a unique
    // (calendar_id, user_id) constraint.
    Optional<CalendarMembershipEntity>
            findByCalendar_IdAndUserIdAndDeletedAtIsNull(
                    String calendarId, String userId);

    // Includes PENDING rows; excludes removed (soft-deleted) ones.
    List<CalendarMembershipEntity>
            findAllByCalendar_IdAndDeletedAtIsNullOrderByCreatedAtAsc(
                    String calendarId);
}
