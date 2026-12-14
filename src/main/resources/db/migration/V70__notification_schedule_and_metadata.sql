-- V70: Notification reminder state, belt exam publication metadata, marketing token health, auth session device fingerprint

CREATE TABLE IF NOT EXISTS notification.notification_reminder_state (
    notification_reminder_state_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    notification_key VARCHAR(80) NOT NULL,
    business_entity_id UUID NOT NULL,
    last_sent_at TIMESTAMP NULL,
    reminder_count INTEGER NOT NULL DEFAULT 0,
    next_due_at TIMESTAMP NULL,
    stopped BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_notification_reminder_state UNIQUE (tenant_id, notification_key, business_entity_id)
);

CREATE INDEX IF NOT EXISTS idx_notification_reminder_due
    ON notification.notification_reminder_state(tenant_id, stopped, next_due_at)
    WHERE stopped = false;

ALTER TABLE notification.notification_reminder_state ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification.notification_reminder_state FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON notification.notification_reminder_state;
CREATE POLICY tenant_isolation_policy ON notification.notification_reminder_state
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE training.belt_exam
    ADD COLUMN IF NOT EXISTS published BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS published_by_user_id UUID NULL REFERENCES security.users(user_id),
    ADD COLUMN IF NOT EXISTS publication_version INTEGER NOT NULL DEFAULT 0;

ALTER TABLE marketing.marketing_social_account
    ADD COLUMN IF NOT EXISTS token_expires_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS consecutive_sync_failures INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_sync_error_code VARCHAR(80) NULL;

ALTER TABLE security.auth_session
    ADD COLUMN IF NOT EXISTS device_fingerprint VARCHAR(128) NULL;
