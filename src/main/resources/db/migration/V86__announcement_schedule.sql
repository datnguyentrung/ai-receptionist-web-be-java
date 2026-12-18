-- Scheduled manual announcements. The worker re-validates permission/assignment/recipients at run time and sends through
-- the one existing send path, using the schedule id as clientRequestId (idempotent across instances).
CREATE TABLE IF NOT EXISTS notification.announcement_schedule (
    announcement_schedule_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    created_by_user_id UUID NOT NULL REFERENCES security.users(user_id),
    created_by_person_id UUID NULL,
    created_relationship_type VARCHAR(30) NULL,
    client_request_id UUID NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    scheduled_at TIMESTAMP NOT NULL,                 -- local time Asia/Ho_Chi_Minh, like the rest of the notification schema
    payload JSONB NOT NULL,                          -- {title, body, urgent, targets[{type,id}], audiences[]}
    status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
    failure_reason VARCHAR(80) NULL,
    notification_id UUID NULL REFERENCES notification.notification(notification_id),
    attempt_count INTEGER NOT NULL DEFAULT 0,
    lease_token UUID NULL,
    lease_until TIMESTAMP NULL,
    executed_at TIMESTAMP NULL,
    canceled_at TIMESTAMP NULL,
    canceled_by_user_id UUID NULL REFERENCES security.users(user_id),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT ck_announcement_schedule_status CHECK (status IN ('SCHEDULED', 'PROCESSING', 'SENT', 'CANCELED', 'FAILED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_announcement_schedule_request
    ON notification.announcement_schedule(tenant_id, created_by_user_id, client_request_id);

CREATE INDEX IF NOT EXISTS idx_announcement_schedule_due
    ON notification.announcement_schedule(tenant_id, scheduled_at)
    WHERE status IN ('SCHEDULED', 'PROCESSING');

CREATE INDEX IF NOT EXISTS idx_announcement_schedule_owner
    ON notification.announcement_schedule(tenant_id, created_by_user_id, scheduled_at DESC);

ALTER TABLE notification.announcement_schedule ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification.announcement_schedule FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON notification.announcement_schedule;
CREATE POLICY tenant_isolation_policy ON notification.announcement_schedule
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());
