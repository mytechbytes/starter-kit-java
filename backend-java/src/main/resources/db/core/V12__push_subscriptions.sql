-- Browsers that asked to be sent notifications, each tied to the sign-in that asked. Nothing goes to one whose sign-in
-- has ended, run out or been cleared away; signing in again on it ties it to the new one.
CREATE TABLE push_subscriptions (
    id            uuid PRIMARY KEY,
    user_id       uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    session_id    uuid REFERENCES user_sessions (id) ON DELETE SET NULL,
    -- The address works like a password, so it and the keys are encrypted; its hash finds it.
    endpoint_hash bytea       NOT NULL,
    subscription  bytea       NOT NULL,
    device        text        NOT NULL DEFAULT '' CHECK (length(device) <= 200),
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT push_subscriptions_endpoint_key UNIQUE (endpoint_hash)
);
CREATE INDEX push_subscriptions_user_idx ON push_subscriptions (user_id);
CREATE INDEX push_subscriptions_session_idx ON push_subscriptions (session_id);

ALTER TABLE notification_preferences DROP CONSTRAINT notification_preferences_channel_check;
ALTER TABLE notification_preferences ADD CONSTRAINT notification_preferences_channel_check
    CHECK (channel IN ('in_app', 'email', 'sms', 'push'));
ALTER TABLE notification_deliveries DROP CONSTRAINT notification_deliveries_channel_check;
ALTER TABLE notification_deliveries ADD CONSTRAINT notification_deliveries_channel_check
    CHECK (channel IN ('email', 'sms', 'push'));
