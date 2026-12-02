package net.bp4k.locationlens.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.MembershipStatus;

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

    // Status-filtered variants of the two queries above. Calendar access
    // must pass MembershipStatus.ACTIVE so that a pending invitation grants
    // nothing.
    @EntityGraph(attributePaths = "calendar")
    List<CalendarMembershipEntity>
            findAllByUserIdAndStatusAndDeletedAtIsNullOrderByCreatedAtAsc(
                    String userId, MembershipStatus status);

    Optional<CalendarMembershipEntity>
            findByCalendar_IdAndUserIdAndStatusAndDeletedAtIsNull(
                    String calendarId, String userId, MembershipStatus status);

    // Includes removed (soft-deleted) rows. Used by invite, which must reuse
    // a removed row because of the unique (calendar_id, user_id) constraint.
    Optional<CalendarMembershipEntity> findByCalendar_IdAndUserId(
            String calendarId, String userId);

    // Includes PENDING rows; excludes removed (soft-deleted) ones.
    List<CalendarMembershipEntity>
            findAllByCalendar_IdAndDeletedAtIsNullOrderByCreatedAtAsc(
                    String calendarId);

    // Conditional, status-only update: never resurrect a revoked invite or overwrite its role.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update CalendarMembershipEntity m
            set m.status = net.bp4k.locationlens.enums.MembershipStatus.ACTIVE
            where m.calendar.id = :calendarId and m.userId = :userId
              and m.status = net.bp4k.locationlens.enums.MembershipStatus.PENDING
              and m.deletedAt is null
              and exists (select c.id from CalendarEntity c
                          where c.id = :calendarId and c.deletedAt is null)
            """)
    int acceptPendingInvitation(@Param("calendarId") String calendarId, @Param("userId") String userId);
}
