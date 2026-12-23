-- ============================================================================
-- V94: Tao bang catalog.course_schedule_link (gan lich dung chung giua cac khoa)
--      va bo sung cot slot_type tren training.student_enrollment_schedule
-- ============================================================================

CREATE TABLE IF NOT EXISTS catalog.course_schedule_link (
    course_schedule_link_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    course_id UUID NOT NULL REFERENCES catalog.course(course_id),
    course_schedule_id UUID NOT NULL REFERENCES catalog.course_schedule(course_schedule_id),
    session_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    start_date DATE,
    end_date DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_course_schedule_link_course_schedule UNIQUE (course_id, course_schedule_id),
    CONSTRAINT chk_course_schedule_link_session_type CHECK (session_type IN ('REQUIRED', 'STANDARD')),
    CONSTRAINT chk_course_schedule_link_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);

CREATE INDEX IF NOT EXISTS idx_course_schedule_link_course_status
    ON catalog.course_schedule_link (course_id, status);

CREATE INDEX IF NOT EXISTS idx_course_schedule_link_schedule
    ON catalog.course_schedule_link (course_schedule_id);

-- Bat Row-Level Security (RLS) theo chuan multi-tenant V43
ALTER TABLE catalog.course_schedule_link ENABLE ROW LEVEL SECURITY;
ALTER TABLE catalog.course_schedule_link FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON catalog.course_schedule_link;
CREATE POLICY tenant_isolation_policy ON catalog.course_schedule_link
    USING (tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

-- Bo sung cot slot_type tren training.student_enrollment_schedule
ALTER TABLE training.student_enrollment_schedule
    ADD COLUMN IF NOT EXISTS slot_type VARCHAR(20);

UPDATE training.student_enrollment_schedule ses
SET slot_type = cs.session_type
FROM catalog.course_schedule cs
WHERE cs.course_schedule_id = ses.course_schedule_id
  AND ses.slot_type IS NULL;

ALTER TABLE training.student_enrollment_schedule
    ALTER COLUMN slot_type SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_student_enrollment_schedule_slot_type'
    ) THEN
        ALTER TABLE training.student_enrollment_schedule
            ADD CONSTRAINT chk_student_enrollment_schedule_slot_type
            CHECK (slot_type IN ('REQUIRED', 'STANDARD'));
    END IF;
END $$;
