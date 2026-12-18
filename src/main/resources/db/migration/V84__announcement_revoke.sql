-- Announcement revoke: orthogonal to publish_status (delivery). Nothing is deleted; rows are only hidden from inbox queries.
ALTER TABLE notification.notification
    ADD COLUMN IF NOT EXISTS revoked_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS revoked_by_user_id UUID NULL,
    ADD COLUMN IF NOT EXISTS revoke_reason VARCHAR(500) NULL;

ALTER TABLE notification.notification
    ADD CONSTRAINT fk_notification_revoked_by_user FOREIGN KEY (revoked_by_user_id) REFERENCES security.users(user_id);

ALTER TABLE notification.notification
    ADD CONSTRAINT ck_notification_revoke_consistent CHECK (
        (revoked_at IS NULL AND revoked_by_user_id IS NULL AND revoke_reason IS NULL)
        OR (revoked_at IS NOT NULL AND revoked_by_user_id IS NOT NULL AND revoke_reason IS NOT NULL));

CREATE INDEX IF NOT EXISTS idx_notification_announcement_revoked
    ON notification.notification(tenant_id, revoked_at)
    WHERE revoked_at IS NOT NULL;
