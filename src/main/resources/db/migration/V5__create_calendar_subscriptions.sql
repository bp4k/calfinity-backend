CREATE TABLE calendar_subscriptions (
    id UUID PRIMARY KEY,
    calendar_id VARCHAR(36) NOT NULL REFERENCES calendars (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_calendar_subscriptions_calendar ON calendar_subscriptions (calendar_id, created_at);
