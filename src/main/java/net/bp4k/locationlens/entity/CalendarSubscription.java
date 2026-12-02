package net.bp4k.locationlens.entity;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "calendar_subscriptions")
public class CalendarSubscription {
    @Id
    private UUID id;

    @Column(name = "calendar_id", nullable = false, length = 36)
    private String calendarId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CalendarSubscription() {
    }

    public CalendarSubscription(String calendarId, String tokenHash) {
        this.id = UUID.randomUUID();
        this.calendarId = calendarId;
        this.tokenHash = tokenHash;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getCalendarId() {
        return calendarId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
