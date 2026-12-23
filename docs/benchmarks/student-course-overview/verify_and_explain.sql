-- Repeatable verification & EXPLAIN (ANALYZE, BUFFERS, SETTINGS) script
-- for GET /api/v1/student-enrollments/course/{courseId}/students/{personId}/overview?month=YYYY-MM
--
-- Usage (test/staging DB ONLY — never run load tests against production):
--   Works in any SQL editor (Supabase SQL Editor, pgAdmin, DBeaver, psql).
--   Replace the placeholder UUIDs/dates in the `set_config` block below before running.
--   Execute using the application DB role so V43 FORCE RLS policies apply identically to runtime.

-- 1. Environment & schema inventory
SELECT version();
SHOW work_mem;
SHOW shared_buffers;
SHOW random_page_cost;
SHOW effective_cache_size;

SELECT schemaname, tablename, indexname, indexdef
FROM pg_indexes
WHERE (schemaname, tablename) IN (
    ('core', 'person'),
    ('core', 'user_person'),
    ('core', 'branch'),
    ('catalog', 'course'),
    ('catalog', 'course_schedule'),
    ('catalog', 'training_plan'),
    ('finance', 'course_purchase'),
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'class_session'),
    ('training', 'session_attendance'),
    ('training', 'course_staff_assignment')
)
ORDER BY schemaname, tablename, indexname;

SELECT n.nspname AS schema_name, c.relname AS table_name, con.conname, con.contype,
       pg_get_constraintdef(con.oid) AS definition
FROM pg_constraint con
JOIN pg_class c ON c.oid = con.conrelid
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE (n.nspname, c.relname) IN (
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'class_session'),
    ('training', 'session_attendance'),
    ('training', 'course_staff_assignment')
)
ORDER BY n.nspname, c.relname, con.conname;

SELECT schemaname, tablename, policyname, cmd, roles, qual
FROM pg_policies
WHERE (schemaname, tablename) IN (
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'class_session'),
    ('training', 'session_attendance')
)
ORDER BY schemaname, tablename, policyname;

-- 2. EXPLAIN plans under tenant RLS context
BEGIN;
SELECT
    set_config('app.tenant_id', '00000000-0000-4000-8000-000000000001', true),
    set_config('app.bench_course_id', '00000000-0000-4000-8000-000000000000', true),   -- replace with real course_id
    set_config('app.bench_person_id', '00000000-0000-4000-8000-000000000000', true),   -- replace with real person_id
    set_config('app.bench_as_of_date', '2026-12-23', true),
    set_config('app.bench_month_start', '2026-12-01', true),
    set_config('app.bench_next_month_start', '2027-01-01', true);

-- 2a. Production baseline: Active packages + active/effective schedules flat projection
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT
    e.student_enrollment_id,
    e.course_purchase_id,
    cp.training_plan_id,
    tp.duration_months,
    tp.included_session_count,
    tp.required_sessions_per_week,
    tp.standard_sessions_per_week,
    e.status AS enrollment_status,
    e.start_date,
    e.end_date,
    cs.course_schedule_id,
    cs.branch_id,
    b.name AS branch_name,
    cs.weekday,
    cs.start_time,
    cs.end_time,
    cs.session_type,
    cs.status AS schedule_status,
    ses.effective_from,
    ses.effective_to
FROM training.student_enrollment e
JOIN finance.course_purchase cp
  ON cp.tenant_id = e.tenant_id
 AND cp.course_purchase_id = e.course_purchase_id
JOIN catalog.training_plan tp
  ON tp.tenant_id = cp.tenant_id
 AND tp.training_plan_id = cp.training_plan_id
LEFT JOIN training.student_enrollment_schedule ses
  ON ses.tenant_id = e.tenant_id
 AND ses.student_enrollment_id = e.student_enrollment_id
 AND ses.status = 'ACTIVE'
 AND (ses.effective_from IS NULL OR ses.effective_from <= current_setting('app.bench_as_of_date')::date)
 AND (ses.effective_to IS NULL OR ses.effective_to >= current_setting('app.bench_as_of_date')::date)
 AND EXISTS (
     SELECT 1
     FROM catalog.course_schedule cs_f
     WHERE cs_f.tenant_id = ses.tenant_id
       AND cs_f.course_schedule_id = ses.course_schedule_id
       AND cs_f.course_id = current_setting('app.bench_course_id')::uuid
       AND cs_f.status = 'ACTIVE'
       AND cs_f.start_date <= current_setting('app.bench_as_of_date')::date
       AND (cs_f.end_date IS NULL OR cs_f.end_date >= current_setting('app.bench_as_of_date')::date)
 )
LEFT JOIN catalog.course_schedule cs
  ON cs.tenant_id = ses.tenant_id
 AND cs.course_schedule_id = ses.course_schedule_id
LEFT JOIN core.branch b
  ON b.tenant_id = cs.tenant_id
 AND b.branch_id = cs.branch_id
WHERE e.tenant_id = current_setting('app.tenant_id')::uuid
  AND e.student_person_id = current_setting('app.bench_person_id')::uuid
  AND e.status = 'ACTIVE'
  AND e.start_date <= current_setting('app.bench_as_of_date')::date
  AND e.end_date >= current_setting('app.bench_as_of_date')::date
  AND EXISTS (
      SELECT 1
      FROM training.student_enrollment_schedule ses_chk
      JOIN catalog.course_schedule cs_chk
        ON cs_chk.tenant_id = ses_chk.tenant_id
       AND cs_chk.course_schedule_id = ses_chk.course_schedule_id
      WHERE ses_chk.tenant_id = e.tenant_id
        AND ses_chk.student_enrollment_id = e.student_enrollment_id
        AND cs_chk.course_id = current_setting('app.bench_course_id')::uuid
  )
ORDER BY
    e.start_date DESC,
    e.end_date DESC,
    e.student_enrollment_id ASC,
    cs.weekday ASC NULLS LAST,
    cs.start_time ASC NULLS LAST,
    cs.course_schedule_id ASC NULLS LAST;

-- 2b. Production baseline: Monthly attendance aggregate (unrestricted scope)
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT
    COUNT(*) AS total_records,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'PRESENT') AS present_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'ABSENT') AS absent_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'EXCUSED') AS excused_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'MAKEUP') AS makeup_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'LATE') AS late_count
FROM training.session_attendance sa
JOIN training.class_session s
  ON s.tenant_id = sa.tenant_id
 AND s.class_session_id = sa.class_session_id
WHERE sa.tenant_id = current_setting('app.tenant_id')::uuid
  AND sa.person_id = current_setting('app.bench_person_id')::uuid
  AND s.course_id = current_setting('app.bench_course_id')::uuid
  AND s.session_date >= current_setting('app.bench_month_start')::date
  AND s.session_date < current_setting('app.bench_next_month_start')::date;

-- 2c. Comparison candidate: Course/month-first aggregate via (course_id, session_date) -> unique (tenant_id, class_session_id, person_id)
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT
    COUNT(*) AS total_records,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'PRESENT') AS present_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'ABSENT') AS absent_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'EXCUSED') AS excused_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'MAKEUP') AS makeup_count,
    COUNT(*) FILTER (WHERE sa.attendance_status = 'LATE') AS late_count
FROM training.class_session s
JOIN training.session_attendance sa
  ON sa.tenant_id = s.tenant_id
 AND sa.class_session_id = s.class_session_id
 AND sa.person_id = current_setting('app.bench_person_id')::uuid
WHERE s.tenant_id = current_setting('app.tenant_id')::uuid
  AND s.course_id = current_setting('app.bench_course_id')::uuid
  AND s.session_date >= current_setting('app.bench_month_start')::date
  AND s.session_date < current_setting('app.bench_next_month_start')::date;

ROLLBACK;
