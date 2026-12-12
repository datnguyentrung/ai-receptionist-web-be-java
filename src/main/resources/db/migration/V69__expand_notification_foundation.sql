-- V69: Mo rong he thong Notification (14 NotificationType, occurrence idempotency, 3-tier policy/preference)

ALTER TABLE notification.notification DROP CONSTRAINT IF EXISTS ck_notification_type;
ALTER TABLE notification.notification ADD CONSTRAINT ck_notification_type CHECK (notification_type IN (
    'SYSTEM',
    'ATTENDANCE',
    'TUITION',
    'CLASS_SCHEDULE',
    'COACH_TIMESHEET',
    'ANNOUNCEMENT',
    'CLASS_SESSION_REPORT',
    'DEVICE_ALERT',
    'FINANCE',
    'CRM',
    'MARKETING',
    'STAFF_ASSIGNMENT',
    'BELT_EXAM',
    'SECURITY'
));

ALTER TABLE notification.notification
    ADD COLUMN IF NOT EXISTS notification_key VARCHAR(80) NULL,
    ADD COLUMN IF NOT EXISTS occurrence_key VARCHAR(200) NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_notification_tenant_occurrence
    ON notification.notification(tenant_id, occurrence_key)
    WHERE occurrence_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_notification_tenant_key_created
    ON notification.notification(tenant_id, notification_key, created_at DESC)
    WHERE notification_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS notification.tenant_notification_policy (
    tenant_notification_policy_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    notification_key VARCHAR(80) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    params_json TEXT NOT NULL DEFAULT '{}',
    version BIGINT NOT NULL DEFAULT 0,
    updated_by_user_id UUID NULL REFERENCES security.users(user_id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_tenant_notification_policy UNIQUE (tenant_id, notification_key)
);

CREATE TABLE IF NOT EXISTS notification.user_notification_preference (
    user_notification_preference_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    user_id UUID NOT NULL REFERENCES security.users(user_id),
    preference_group VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    push_enabled BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_user_notification_preference UNIQUE (tenant_id, user_id, preference_group)
);

ALTER TABLE notification.tenant_notification_policy ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification.tenant_notification_policy FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON notification.tenant_notification_policy;
CREATE POLICY tenant_isolation_policy ON notification.tenant_notification_policy
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE notification.user_notification_preference ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification.user_notification_preference FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON notification.user_notification_preference;
CREATE POLICY tenant_isolation_policy ON notification.user_notification_preference
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());
