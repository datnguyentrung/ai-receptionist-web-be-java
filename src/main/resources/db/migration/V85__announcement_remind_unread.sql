-- Remind-unread for manual announcements. No new inbox rows are created: the lead row of each unread account is
-- re-queued on the existing push queue and flagged so the worker re-checks "still unread" right before sending.
ALTER TABLE notification.notification_recipient
    ADD COLUMN IF NOT EXISTS remind_pending BOOLEAN NOT NULL DEFAULT FALSE;

-- Audit + idempotency for announcement actions (REMIND today; extensible). One row per (announcement, action, clientRequestId).
CREATE TABLE IF NOT EXISTS notification.announcement_action_log (
    announcement_action_log_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    notification_id UUID NOT NULL REFERENCES notification.notification(notification_id),
    action VARCHAR(30) NOT NULL,
    client_request_id UUID NOT NULL,
    actor_user_id UUID NOT NULL REFERENCES security.users(user_id),
    affected_account_count INTEGER NOT NULL DEFAULT 0,
    sequence_no INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT ck_announcement_action_log_action CHECK (action IN ('REMIND'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_announcement_action_log_idempotency
    ON notification.announcement_action_log(tenant_id, notification_id, action, client_request_id);

CREATE INDEX IF NOT EXISTS idx_announcement_action_log_notification
    ON notification.announcement_action_log(notification_id, created_at DESC);

ALTER TABLE notification.announcement_action_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification.announcement_action_log FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON notification.announcement_action_log;
CREATE POLICY tenant_isolation_policy ON notification.announcement_action_log
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());
