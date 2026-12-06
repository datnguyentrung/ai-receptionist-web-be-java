WITH memberships AS (
 SELECT r.tenant_id,r.training_plan_id,ar.target_course_id AS course_id
 FROM catalog.training_plan_requirement r
 JOIN catalog.training_plan_access_rule ar ON ar.tenant_id=r.tenant_id AND ar.training_plan_requirement_id=r.training_plan_requirement_id
 GROUP BY 1,2,3
), actual_courses AS (
 SELECT p.tenant_id,p.training_plan_id,e.student_enrollment_id,cs.course_id
 FROM finance.course_purchase p
 JOIN training.student_enrollment e ON e.course_purchase_id=p.course_purchase_id AND e.tenant_id=p.tenant_id
 JOIN training.student_enrollment_schedule es ON es.student_enrollment_id=e.student_enrollment_id AND es.tenant_id=e.tenant_id
 JOIN catalog.course_schedule cs ON cs.course_schedule_id=es.course_schedule_id AND cs.tenant_id=es.tenant_id
 GROUP BY 1,2,3,4
)
SELECT json_build_object(
 'planId',p.training_plan_id,'tenantId',p.tenant_id,
 'courses',COALESCE((SELECT json_agg(json_build_object('courseId',c.course_id,'name',c.name)) FROM memberships m JOIN catalog.course c ON c.course_id=m.course_id AND c.tenant_id=m.tenant_id WHERE m.training_plan_id=p.training_plan_id AND m.tenant_id=p.tenant_id),'[]'::json),
 'quota',COALESCE((SELECT json_agg(json_build_object('type',r.session_type,'weekly',r.sessions_per_week)) FROM catalog.training_plan_requirement r WHERE r.training_plan_id=p.training_plan_id AND r.tenant_id=p.tenant_id),'[]'::json),
 'purchaseCount',(SELECT count(*) FROM finance.course_purchase cp WHERE cp.training_plan_id=p.training_plan_id AND cp.tenant_id=p.tenant_id),
 'enrollmentCourses',COALESCE((SELECT json_agg(json_build_object('enrollmentId',a.student_enrollment_id,'courseId',a.course_id)) FROM actual_courses a WHERE a.training_plan_id=p.training_plan_id AND a.tenant_id=p.tenant_id),'[]'::json),
 'typeMismatches',(SELECT count(*) FROM catalog.training_plan_requirement r JOIN catalog.training_plan_access_rule ar ON ar.training_plan_requirement_id=r.training_plan_requirement_id AND ar.tenant_id=r.tenant_id JOIN catalog.course_schedule cs ON cs.course_id=ar.target_course_id AND cs.tenant_id=ar.tenant_id WHERE r.training_plan_id=p.training_plan_id AND r.tenant_id=p.tenant_id AND cs.session_type<>r.session_type)
)::text FROM catalog.training_plan p ORDER BY p.tenant_id,p.training_plan_id;
