-- Adds invitation status to memberships (see CalendarMembershipEntity.status).
-- Existing memberships predate invitations, so they become ACTIVE.
ALTER TABLE calendar_memberships
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('PENDING', 'ACTIVE'));
