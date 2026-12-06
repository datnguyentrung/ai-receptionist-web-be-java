SELECT json_build_object(
 'planId',p.training_plan_id,'courseId',p.course_id,'courseName',c.name,
 'requiredSessionsPerWeek',p.required_sessions_per_week,'standardSessionsPerWeek',p.standard_sessions_per_week,
 'schemaVersion',(SELECT version FROM public.flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1),
 'hasLegacyTables',to_regclass('catalog.training_plan_requirement') IS NOT NULL OR to_regclass('catalog.training_plan_access_rule') IS NOT NULL
)::text
FROM catalog.training_plan p JOIN catalog.course c ON c.tenant_id=p.tenant_id AND c.course_id=p.course_id
ORDER BY p.tenant_id,p.training_plan_id;
