LOCK TABLE catalog.training_plan, catalog.training_plan_requirement, catalog.training_plan_access_rule,
 finance.course_purchase, training.student_enrollment, training.student_enrollment_schedule,
 training.student_session_booking, catalog.course_schedule IN SHARE ROW EXCLUSIVE MODE;
-- Preserve legacy configuration for auditing; application roles receive no read policy.
CREATE TABLE catalog.training_plan_legacy_v58 (tenant_id UUID NOT NULL, training_plan_id UUID NOT NULL,
    plan JSONB NOT NULL, requirements JSONB NOT NULL, access_rules JSONB NOT NULL,
    PRIMARY KEY(tenant_id,training_plan_id));
INSERT INTO catalog.training_plan_legacy_v58
SELECT p.tenant_id,p.training_plan_id,to_jsonb(p),
 COALESCE((SELECT jsonb_agg(to_jsonb(r)) FROM catalog.training_plan_requirement r WHERE r.tenant_id=p.tenant_id AND r.training_plan_id=p.training_plan_id),'[]'),
 COALESCE((SELECT jsonb_agg(to_jsonb(ar)) FROM catalog.training_plan_access_rule ar JOIN catalog.training_plan_requirement r ON r.tenant_id=ar.tenant_id AND r.training_plan_requirement_id=ar.training_plan_requirement_id WHERE r.tenant_id=p.tenant_id AND r.training_plan_id=p.training_plan_id),'[]')
FROM catalog.training_plan p;
ALTER TABLE catalog.training_plan_legacy_v58 ENABLE ROW LEVEL SECURITY;
ALTER TABLE catalog.training_plan_legacy_v58 FORCE ROW LEVEL SECURITY;

WITH candidates AS (
 SELECT r.tenant_id,r.training_plan_id,min(ar.target_course_id::text)::uuid course_id
 FROM catalog.training_plan_requirement r JOIN catalog.training_plan_access_rule ar
 ON ar.tenant_id=r.tenant_id AND ar.training_plan_requirement_id=r.training_plan_requirement_id
 GROUP BY 1,2 HAVING count(DISTINCT ar.target_course_id)=1
)
UPDATE catalog.training_plan p SET course_id=c.course_id FROM candidates c
WHERE p.tenant_id=c.tenant_id AND p.training_plan_id=c.training_plan_id;
-- Explicit mapping approved by the user for the previously cross-course plan.
UPDATE catalog.training_plan SET course_id='4631475a-4959-405f-8c72-3ad73c1c48df'
WHERE tenant_id='00000000-0000-4000-8000-000000000001'
AND training_plan_id='6a0d59a9-a42a-4058-9575-f876c10be6bb';
UPDATE catalog.training_plan p SET required_sessions_per_week=0,
 standard_sessions_per_week=COALESCE((SELECT sum(r.sessions_per_week) FROM catalog.training_plan_requirement r WHERE r.tenant_id=p.tenant_id AND r.training_plan_id=p.training_plan_id),0);
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM catalog.training_plan WHERE course_id IS NULL OR standard_sessions_per_week<=0) THEN
  RAISE EXCEPTION 'V58: unresolved plan course or nonpositive weekly quota';
 END IF;
 IF EXISTS(SELECT 1 FROM training.student_enrollment e JOIN finance.course_purchase p ON p.tenant_id=e.tenant_id AND p.course_purchase_id=e.course_purchase_id JOIN catalog.training_plan tp ON tp.tenant_id=p.tenant_id AND tp.training_plan_id=p.training_plan_id JOIN training.student_enrollment_schedule es ON es.tenant_id=e.tenant_id AND es.student_enrollment_id=e.student_enrollment_id JOIN catalog.course_schedule cs ON cs.tenant_id=es.tenant_id AND cs.course_schedule_id=es.course_schedule_id WHERE cs.course_id<>tp.course_id OR cs.session_type<>'STANDARD') THEN
  RAISE EXCEPTION 'V58: enrollment history incompatible with approved course/quota mapping';
 END IF;
 IF EXISTS(SELECT 1 FROM training.student_session_booking b JOIN training.student_enrollment e ON e.tenant_id=b.tenant_id AND e.student_enrollment_id=b.student_enrollment_id JOIN finance.course_purchase p ON p.tenant_id=e.tenant_id AND p.course_purchase_id=e.course_purchase_id JOIN catalog.training_plan tp ON tp.tenant_id=p.tenant_id AND tp.training_plan_id=p.training_plan_id JOIN training.class_session cs ON cs.tenant_id=b.tenant_id AND cs.class_session_id=b.class_session_id WHERE cs.course_id<>tp.course_id OR cs.schedule_session_type<>'STANDARD') THEN
  RAISE EXCEPTION 'V58: booking history incompatible with approved mapping';
 END IF;
END $$;
ALTER TABLE catalog.training_plan ALTER COLUMN course_id SET NOT NULL,
 ALTER COLUMN required_sessions_per_week SET NOT NULL, ALTER COLUMN standard_sessions_per_week SET NOT NULL,
 DROP COLUMN level;
ALTER TABLE training.student_enrollment_schedule DROP COLUMN training_plan_requirement_id;
ALTER TABLE training.student_session_booking DROP COLUMN training_plan_requirement_id;
DROP TABLE catalog.training_plan_access_rule;
DROP TABLE catalog.training_plan_requirement;

DELETE FROM security.role_permission WHERE permission_id IN
 (SELECT permission_id FROM security.permission WHERE model IN ('TRAINING_PLAN_REQUIREMENT','TRAINING_PLAN_ACCESS_RULE'));
DELETE FROM security.permission WHERE model IN ('TRAINING_PLAN_REQUIREMENT','TRAINING_PLAN_ACCESS_RULE');
