-- Repair legacy single-type plans whose requirement type disagrees with all
-- their course memberships. Preserve the requirement ID and weekly quota.
UPDATE catalog.training_plan_requirement r
SET session_type = 'STANDARD'
WHERE r.session_type = 'REQUIRED'
  AND NOT EXISTS (SELECT 1 FROM catalog.training_plan_requirement other
                  WHERE other.tenant_id = r.tenant_id AND other.training_plan_id = r.training_plan_id
                    AND other.training_plan_requirement_id <> r.training_plan_requirement_id)
  AND EXISTS (SELECT 1 FROM catalog.training_plan_access_rule ar
              WHERE ar.tenant_id = r.tenant_id AND ar.training_plan_id = r.training_plan_id)
  AND NOT EXISTS (SELECT 1 FROM catalog.training_plan_access_rule ar
                  WHERE ar.tenant_id = r.tenant_id AND ar.training_plan_id = r.training_plan_id
                    AND ar.session_type <> 'STANDARD')
  AND NOT EXISTS (SELECT 1 FROM catalog.training_plan_access_rule ar
                  JOIN catalog.course_schedule cs ON cs.tenant_id = ar.tenant_id AND cs.course_id = ar.target_course_id
                  WHERE ar.tenant_id = r.tenant_id AND ar.training_plan_id = r.training_plan_id
                    AND cs.session_type <> 'STANDARD');

-- Preserve existing rules; abort rather than invent a quota for orphan rules.
ALTER TABLE catalog.training_plan_access_rule ADD COLUMN training_plan_requirement_id UUID;
UPDATE catalog.training_plan_access_rule ar
SET training_plan_requirement_id = r.training_plan_requirement_id
FROM catalog.training_plan_requirement r
WHERE r.tenant_id = ar.tenant_id AND r.training_plan_id = ar.training_plan_id
  AND r.session_type = ar.session_type;
DO $$ BEGIN
 IF EXISTS (SELECT 1 FROM catalog.training_plan_access_rule WHERE training_plan_requirement_id IS NULL) THEN
  RAISE EXCEPTION 'Access rules without a matching requirement: configure the plan/session-type requirement before retrying V56';
 END IF;
END $$;
ALTER TABLE catalog.training_plan_access_rule ALTER COLUMN training_plan_requirement_id SET NOT NULL;
ALTER TABLE catalog.training_plan_access_rule ADD CONSTRAINT fk_access_rule_tenant_requirement
 FOREIGN KEY (tenant_id, training_plan_requirement_id)
 REFERENCES catalog.training_plan_requirement(tenant_id, training_plan_requirement_id);
ALTER TABLE catalog.training_plan_access_rule DROP COLUMN training_plan_id;
ALTER TABLE catalog.training_plan_access_rule DROP COLUMN session_type;
ALTER TABLE catalog.training_plan_access_rule ADD CONSTRAINT uk_training_plan_access_requirement_course
 UNIQUE (tenant_id, training_plan_requirement_id, target_course_id);
CREATE INDEX idx_training_plan_access_course ON catalog.training_plan_access_rule(target_course_id);
