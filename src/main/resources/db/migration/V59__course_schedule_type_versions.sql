ALTER TABLE catalog.course_schedule ADD COLUMN successor_schedule_id UUID;
ALTER TABLE catalog.course_schedule
    ADD CONSTRAINT fk_course_schedule_successor
    FOREIGN KEY (tenant_id, successor_schedule_id)
    REFERENCES catalog.course_schedule(tenant_id, course_schedule_id),
    ADD CONSTRAINT ck_course_schedule_successor_not_self
    CHECK (successor_schedule_id IS NULL OR successor_schedule_id <> course_schedule_id);
CREATE INDEX idx_course_schedule_successor ON catalog.course_schedule(tenant_id, successor_schedule_id)
    WHERE successor_schedule_id IS NOT NULL;
