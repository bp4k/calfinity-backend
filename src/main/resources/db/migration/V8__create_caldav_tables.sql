CREATE TABLE caldav_credentials (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(255) NOT NULL,
    password_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX caldav_credentials_user ON caldav_credentials(user_id);
CREATE TABLE caldav_objects (
    calendar_id VARCHAR(36) NOT NULL REFERENCES calendars(id),
    name VARCHAR(255) NOT NULL,
    event_id VARCHAR(36) NOT NULL UNIQUE REFERENCES events(id),
    uid VARCHAR(255) NOT NULL,
    data TEXT NOT NULL,
    event_version BIGINT NOT NULL,
    PRIMARY KEY (calendar_id, name),
    UNIQUE (calendar_id, uid)
);
