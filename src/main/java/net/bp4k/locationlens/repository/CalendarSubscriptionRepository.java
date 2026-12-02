package net.bp4k.locationlens.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import net.bp4k.locationlens.entity.CalendarSubscription;

public interface CalendarSubscriptionRepository extends JpaRepository<CalendarSubscription, UUID> {
    List<CalendarSubscription> findAllByCalendarIdOrderByCreatedAtDesc(String calendarId);
    Optional<CalendarSubscription> findByTokenHash(String tokenHash);
    long deleteByIdAndCalendarId(UUID id, String calendarId);
}
