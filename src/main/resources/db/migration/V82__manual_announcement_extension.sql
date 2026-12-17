-- Manual Announcement: additive extension of notification.notification / notification_recipient.
-- No data is removed; legacy and automatic notifications keep NULL in every new column.

ALTER TABLE notification.notification
    ADD COLUMN IF NOT EXISTS created_by_user_id UUID,
    ADD COLUMN IF NOT EXISTS created_by_person_id UUID,
    ADD COLUMN IF NOT EXISTS audience_spec JSONB,
    ADD COLUMN IF NOT EXISTS client_request_id UUID,
    ADD COLUMN IF NOT EXISTS request_fingerprint VARCHAR(64),
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS publish_status VARCHAR(20),
    ADD COLUMN IF NOT EXISTS publish_completed_at TIMESTAMP;

ALTER TABLE notification.notification
    ADD CONSTRAINT ck_notification_publish_status CHECK (publish_status IS NULL OR publish_status IN (
        'QUEUED', 'PROCESSING', 'COMPLETED', 'PARTIALLY_FAILED', 'FAILED'));

ALTER TABLE notification.notification
    ADD CONSTRAINT fk_notification_created_by_user FOREIGN KEY (created_by_user_id) REFERENCES security.users(user_id);

-- Idempotency: one announcement per (tenant, sender, clientRequestId); race-safe via the index itself.
CREATE UNIQUE INDEX IF NOT EXISTS uk_notification_announcement_request
    ON notification.notification(tenant_id, created_by_user_id, client_request_id)
    WHERE client_request_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_notification_announcement_tenant_published
    ON notification.notification(tenant_id, published_at DESC, notification_id DESC)
    WHERE publish_status IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_notification_announcement_sender
    ON notification.notification(tenant_id, created_by_user_id, published_at DESC)
    WHERE publish_status IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_notification_announcement_open_status
    ON notification.notification(tenant_id, publish_status)
    WHERE publish_status IN ('QUEUED', 'PROCESSING');

ALTER TABLE notification.notification_recipient
    ADD COLUMN IF NOT EXISTS audience_types VARCHAR(60),
    ADD COLUMN IF NOT EXISTS push_status VARCHAR(20),
    ADD COLUMN IF NOT EXISTS push_attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS push_attempt_limit INTEGER NOT NULL DEFAULT 5,
    ADD COLUMN IF NOT EXISTS push_next_attempt_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS push_last_attempt_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS push_last_error_code VARCHAR(40),
    ADD COLUMN IF NOT EXISTS push_lease_until TIMESTAMP,
    ADD COLUMN IF NOT EXISTS push_lease_token UUID,
    ADD COLUMN IF NOT EXISTS push_accepted_at TIMESTAMP;

ALTER TABLE notification.notification_recipient
    ADD CONSTRAINT ck_notification_recipient_push_status CHECK (push_status IS NULL OR push_status IN (
        'PENDING', 'PROCESSING', 'ACCEPTED', 'FAILED', 'SKIPPED', 'COALESCED'));

CREATE INDEX IF NOT EXISTS idx_notification_recipient_notification
    ON notification.notification_recipient(notification_id);

-- Durable queue scan for the delivery worker (PENDING due rows and PROCESSING rows whose lease expired).
CREATE INDEX IF NOT EXISTS idx_notification_recipient_push_queue
    ON notification.notification_recipient(push_next_attempt_at)
    WHERE push_status IN ('PENDING', 'PROCESSING');

CREATE INDEX IF NOT EXISTS idx_notification_recipient_push_stats
    ON notification.notification_recipient(notification_id, push_status)
    WHERE push_status IS NOT NULL;

-- Resolver access paths.
CREATE INDEX IF NOT EXISTS idx_student_enrollment_schedule_active_schedule
    ON training.student_enrollment_schedule(course_schedule_id)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_user_person_person_relationship_active
    ON core.user_person(person_id, relationship_type)
    WHERE active = TRUE;
