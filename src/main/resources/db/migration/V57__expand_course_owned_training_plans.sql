-- Expansion only. Existing APIs continue using their existing fields until cutover.
ALTER TABLE catalog.training_plan
    ADD COLUMN course_id UUID,
    ADD COLUMN required_sessions_per_week INTEGER,
    ADD COLUMN standard_sessions_per_week INTEGER;

ALTER TABLE catalog.training_plan
    ADD CONSTRAINT fk_training_plan_tenant_course
        FOREIGN KEY (tenant_id, course_id) REFERENCES catalog.course(tenant_id, course_id),
    ADD CONSTRAINT ck_training_plan_required_weekly
        CHECK (required_sessions_per_week IS NULL OR required_sessions_per_week >= 0),
    ADD CONSTRAINT ck_training_plan_standard_weekly
        CHECK (standard_sessions_per_week IS NULL OR standard_sessions_per_week >= 0),
    ADD CONSTRAINT ck_training_plan_weekly_total
        CHECK (required_sessions_per_week IS NULL OR standard_sessions_per_week IS NULL
               OR required_sessions_per_week + standard_sessions_per_week > 0);

CREATE INDEX idx_training_plan_tenant_course ON catalog.training_plan(tenant_id, course_id);
