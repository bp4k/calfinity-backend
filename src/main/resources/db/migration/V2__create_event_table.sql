CREATE TABLE events (
    id VARCHAR(36) PRIMARY KEY,
    calendar_id VARCHAR(36) NOT NULL REFERENCES calendars (id),
    created_by_user_id VARCHAR(255) NOT NULL
        CHECK (CHAR_LENGTH(TRIM(created_by_user_id)) > 0),
    title VARCHAR(255) NOT NULL CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    description TEXT,
    location VARCHAR(255),
    all_day BOOLEAN NOT NULL,
    time_zone VARCHAR(255),
    source_system VARCHAR(16) NOT NULL
        CHECK (source_system IN ('GREGORIAN', 'HIJRI', 'MALAYALAM')),
    source_start_year INTEGER NOT NULL,
    source_start_month INTEGER NOT NULL CHECK (source_start_month BETWEEN 1 AND 12),
    source_start_day INTEGER NOT NULL CHECK (source_start_day BETWEEN 1 AND 31),
    source_start_time TIME(6),
    source_end_year INTEGER,
    source_end_month INTEGER CHECK (source_end_month BETWEEN 1 AND 12),
    source_end_day INTEGER CHECK (source_end_day BETWEEN 1 AND 31),
    source_end_time TIME(6),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'DELETED')),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_events_complete_end_date CHECK (
        (source_end_year IS NULL AND source_end_month IS NULL
            AND source_end_day IS NULL AND source_end_time IS NULL)
        OR (source_end_year IS NOT NULL AND source_end_month IS NOT NULL
            AND source_end_day IS NOT NULL)
    ),
    CONSTRAINT ck_events_time_fields CHECK (
        (all_day AND source_start_time IS NULL AND source_end_time IS NULL)
        OR (NOT all_day AND source_start_time IS NOT NULL
            AND time_zone IS NOT NULL AND CHAR_LENGTH(TRIM(time_zone)) > 0
            AND (source_end_year IS NULL OR source_end_time IS NOT NULL))
    )
);

CREATE INDEX idx_events_calendar_status_created
    ON events (calendar_id, status, created_at, id);
