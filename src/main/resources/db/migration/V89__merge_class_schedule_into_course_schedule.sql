-- Merge catalog.class_schedule into catalog.course_schedule and add branch_id to training.class_session.

ALTER TABLE catalog.course_schedule
    ADD COLUMN IF NOT EXISTS branch_id BIGINT,
    ADD COLUMN IF NOT EXISTS weekday VARCHAR(20),
    ADD COLUMN IF NOT EXISTS start_time TIME,
    ADD COLUMN IF NOT EXISTS end_time TIME;

UPDATE catalog.course_schedule cs_link
SET branch_id = cs.branch_id,
    weekday = cs.weekday,
    start_time = cs.start_time,
    end_time = cs.end_time
FROM catalog.class_schedule cs
WHERE cs_link.class_schedule_id = cs.schedule_id;

ALTER TABLE catalog.course_schedule
    ALTER COLUMN branch_id SET NOT NULL,
    ALTER COLUMN weekday SET NOT NULL,
    ALTER COLUMN start_time SET NOT NULL,
    ALTER COLUMN end_time SET NOT NULL;

ALTER TABLE catalog.course_schedule
    ADD CONSTRAINT fk_course_schedule_branch
        FOREIGN KEY (branch_id) REFERENCES core.branch (branch_id),
    ADD CONSTRAINT chk_course_schedule_time_order
        CHECK (end_time > start_time);

DROP INDEX IF EXISTS catalog.idx_course_schedule_class_schedule;

ALTER TABLE catalog.course_schedule
    DROP COLUMN IF EXISTS class_schedule_id;

CREATE INDEX IF NOT EXISTS idx_course_schedule_branch_weekday_time
    ON catalog.course_schedule (branch_id, weekday, start_time);

-- Add branch_id directly to training.class_session and allow nullable schedule_snapshot_id for ad-hoc sessions.
ALTER TABLE training.class_session
    ADD COLUMN IF NOT EXISTS branch_id BIGINT;

UPDATE training.class_session
SET branch_id = schedule_branch_id
WHERE branch_id IS NULL AND schedule_branch_id IS NOT NULL;

ALTER TABLE training.class_session
    ALTER COLUMN branch_id SET NOT NULL,
    ALTER COLUMN schedule_snapshot_id DROP NOT NULL;

ALTER TABLE training.class_session
    ADD CONSTRAINT fk_class_session_branch
        FOREIGN KEY (branch_id) REFERENCES core.branch (branch_id);

CREATE INDEX IF NOT EXISTS idx_class_session_branch_date
    ON training.class_session (branch_id, session_date);

ALTER TABLE training.class_session
    DROP CONSTRAINT IF EXISTS fk_class_session_schedule_snapshot;

DROP TABLE IF EXISTS catalog.class_schedule CASCADE;
