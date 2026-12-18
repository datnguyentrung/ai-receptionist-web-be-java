-- Phase 5 security follow-ups (V84-V86 are untouched):
-- 1) durable audit of revokes in announcement_action_log;
-- 2) recipient-set snapshot stored with each schedule so the worker can detect a large audience change.
ALTER TABLE notification.announcement_action_log DROP CONSTRAINT IF EXISTS ck_announcement_action_log_action;
ALTER TABLE notification.announcement_action_log
    ADD CONSTRAINT ck_announcement_action_log_action CHECK (action IN ('REMIND', 'REVOKE'));

ALTER TABLE notification.announcement_schedule
    ADD COLUMN IF NOT EXISTS recipient_count_at_schedule INTEGER NULL,
    ADD COLUMN IF NOT EXISTS recipient_set_hash VARCHAR(64) NULL;
