-- Additive user-scoped notifications. Existing accounts and workflow data remain untouched.
CREATE TABLE IF NOT EXISTS user_notifications (
    id UUID PRIMARY KEY,
    recipient_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(120) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    type VARCHAR(40) NOT NULL,
    related_request_id VARCHAR(40),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    event_key VARCHAR(160) NOT NULL,
    CONSTRAINT uk_user_notifications_event_key UNIQUE (event_key)
);

CREATE INDEX IF NOT EXISTS ix_user_notifications_recipient_created
    ON user_notifications (recipient_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_user_notifications_recipient_unread_created
    ON user_notifications (recipient_user_id, is_read, created_at DESC);
