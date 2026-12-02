package net.bp4k.locationlens.entity;

import java.time.Instant;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.enums.EventStatus;

@Entity
@Table(name = "events")
public class EventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false, length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id", nullable = false)
    private CalendarEntity calendar;

    @Column(name = "created_by_user_id", nullable = false, updatable = false, length = 255)
    private String createdByUserId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(columnDefinition = "text")
    private String description;

    @Column(length = 255)
    private String location;

    @Column(name = "all_day", nullable = false)
    private boolean allDay;

    @Column(name = "time_zone", length = 255)
    private String timeZone;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_system", nullable = false, length = 16)
    private CalendarSystem sourceSystem;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "year", column = @Column(name = "source_start_year", nullable = false)),
        @AttributeOverride(name = "month", column = @Column(name = "source_start_month", nullable = false)),
        @AttributeOverride(name = "day", column = @Column(name = "source_start_day", nullable = false)),
        @AttributeOverride(name = "time", column = @Column(name = "source_start_time"))
    })
    private SourceDate sourceStart;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "year", column = @Column(name = "source_end_year")),
        @AttributeOverride(name = "month", column = @Column(name = "source_end_month")),
        @AttributeOverride(name = "day", column = @Column(name = "source_end_day")),
        @AttributeOverride(name = "time", column = @Column(name = "source_end_time"))
    })
    private SourceDate sourceEnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private EventStatus status = EventStatus.ACTIVE;

    @Convert(converter = RecurrenceRuleConverter.class)
    @Column(columnDefinition = "text")
    private RecurrenceRuleDto recurrence;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EventEntity() {
    }

    public EventEntity(
            CalendarEntity calendar, String createdByUserId, String title,
            boolean allDay, String timeZone, CalendarSystem sourceSystem,
            SourceDate sourceStart, SourceDate sourceEnd) {
        this.calendar = calendar;
        this.createdByUserId = createdByUserId;
        this.title = title;
        this.allDay = allDay;
        this.timeZone = timeZone;
        this.sourceSystem = sourceSystem;
        this.sourceStart = sourceStart;
        this.sourceEnd = sourceEnd;
    }

    @PrePersist
    void setCreationTimestamps() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void updateTimestamp() {
        updatedAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public CalendarEntity getCalendar() {
        return calendar;
    }

    public void setCalendar(CalendarEntity calendar) {
        this.calendar = calendar;
    }

    public String getCreatedByUserId() {
        return createdByUserId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public boolean isAllDay() {
        return allDay;
    }

    public void setAllDay(boolean allDay) {
        this.allDay = allDay;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public CalendarSystem getSourceSystem() {
        return sourceSystem;
    }

    public void setSourceSystem(CalendarSystem sourceSystem) {
        this.sourceSystem = sourceSystem;
    }

    public SourceDate getSourceStart() {
        return sourceStart;
    }

    public void setSourceStart(SourceDate sourceStart) {
        this.sourceStart = sourceStart;
    }

    public SourceDate getSourceEnd() {
        return sourceEnd;
    }

    public void setSourceEnd(SourceDate sourceEnd) {
        this.sourceEnd = sourceEnd;
    }

    public EventStatus getStatus() {
        return status;
    }

    public void setStatus(EventStatus status) {
        this.status = status;
    }

    public RecurrenceRuleDto getRecurrence() { return recurrence; }

    public void setRecurrence(RecurrenceRuleDto recurrence) { this.recurrence = recurrence; }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
