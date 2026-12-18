-- Manual Announcement Phase 1: history filter by target (jsonb containment).
-- Additive and idempotent: no column, constraint, policy or data change. V82 is untouched.
--
-- Query shape (AnnouncementReadRepository.announcementIdsContainingTarget):
--   audience_spec @> '{"targets":[{"type":"CLASS_SESSION","id":"<uuid>"}]}'
-- jsonb_path_ops is smaller/faster than the default jsonb_ops and supports exactly the @> operator we use.
-- Partial (audience_spec IS NOT NULL): legacy/automatic notifications keep NULL there, so the index only covers
-- manual announcements; the strict @> operator implies NOT NULL so the planner can use it.
-- Row level security is not affected: RLS policies are evaluated at query time on the table, not on index builds.
CREATE INDEX IF NOT EXISTS idx_notification_audience_spec_gin
    ON notification.notification USING GIN (audience_spec jsonb_path_ops)
    WHERE audience_spec IS NOT NULL;
