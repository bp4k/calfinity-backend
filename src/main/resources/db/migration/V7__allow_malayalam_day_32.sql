ALTER TABLE events DROP CONSTRAINT events_source_start_day_check;
ALTER TABLE events DROP CONSTRAINT events_source_end_day_check;
ALTER TABLE events ADD CONSTRAINT events_source_start_day_check CHECK (source_start_day BETWEEN 1 AND 32);
ALTER TABLE events ADD CONSTRAINT events_source_end_day_check CHECK (source_end_day BETWEEN 1 AND 32);
