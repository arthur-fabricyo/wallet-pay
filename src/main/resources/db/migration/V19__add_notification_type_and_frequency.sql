-- Frequency per channel: only EMAIL can be DAILY_DIGEST; PUSH is always IMMEDIATE.
ALTER TABLE notification_preferences
    ADD COLUMN frequency VARCHAR(20) NOT NULL DEFAULT 'IMMEDIATE',
    ADD CONSTRAINT ck_notification_preferences_frequency CHECK (frequency IN ('IMMEDIATE', 'DAILY_DIGEST')),
    ADD CONSTRAINT ck_notification_preferences_push_immediate CHECK (channel <> 'PUSH' OR frequency = 'IMMEDIATE');

-- Per notification type, across every channel. Absent row = the type default (enabled).
CREATE TABLE notification_type_preferences (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    type VARCHAR(40) NOT NULL,
    enabled BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_notification_type_preferences_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_notification_type_preferences_user_type UNIQUE (user_id, type)
);

-- Daily e-mail digest: notifications created up to sent_until were already summarised for the user.
CREATE TABLE notification_digests (
    user_id UUID PRIMARY KEY,
    sent_until TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_notification_digests_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
