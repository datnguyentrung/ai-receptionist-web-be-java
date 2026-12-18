-- Rate-limit deferral keeps the original scheduled_at (max-lateness is measured from it); retry time lives here.
ALTER TABLE notification.announcement_schedule ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP NULL;
