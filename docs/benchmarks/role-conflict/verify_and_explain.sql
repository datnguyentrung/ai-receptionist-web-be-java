-- Repeatable schema inventory & EXPLAIN (ANALYZE, BUFFERS, SETTINGS) script
-- for Course Participation Role Conflict EXISTS guards (STUDENT vs STAFF)
--
-- Usage (test/staging DB ONLY — never run load tests against production):
--   Works in any SQL editor (Supabase SQL Editor, pgAdmin, DBeaver, psql).
--   Replace the placeholder UUIDs/dates in the `set_config` block below before running.
--   Execute using the application DB role so V43 FORCE RLS policies apply identically to runtime.

-- ============================================================================
-- 1. Environment, indexes, constraints, and RLS policy inventory
-- ============================================================================
SELECT version();
SHOW work_mem;
SHOW shared_buffers;
SHOW random_page_cost;
SHOW effective_cache_size;

SELECT schemaname, tablename, indexname, indexdef
FROM pg_indexes
WHERE (schemaname, tablename) IN (
    ('core', 'person'),
    ('catalog', 'course_schedule'),
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'course_staff_assignment')
)
ORDER BY schemaname, tablename, indexname;

SELECT n.nspname AS schema_name,
       c.relname AS table_name,
       con.conname,
       con.contype,
       pg_get_constraintdef(con.oid) AS definition
FROM pg_constraint con
JOIN pg_class c ON c.oid = con.conrelid
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE (n.nspname, c.relname) IN (
    ('core', 'person'),
    ('catalog', 'course_schedule'),
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'course_staff_assignment')
)
ORDER BY n.nspname, c.relname, con.conname;

SELECT schemaname, tablename, policyname, permissive, roles, cmd, qual, with_check
FROM pg_policies
WHERE (schemaname, tablename) IN (
    ('core', 'person'),
    ('catalog', 'course_schedule'),
    ('training', 'student_enrollment'),
    ('training', 'student_enrollment_schedule'),
    ('training', 'course_staff_assignment')
)
ORDER BY schemaname, tablename, policyname;

-- ============================================================================
-- 2. EXPLAIN (ANALYZE, BUFFERS, SETTINGS) under tenant RLS context
-- ============================================================================
BEGIN;
SELECT
    set_config('app.tenant_id', '00000000-0000-4000-8000-000000000001', true),        -- replace with real tenant_id
    set_config('app.bench_person_id', '00000000-0000-4000-8000-000000000000', true),  -- replace with real person_id
    set_config('app.bench_course_id', '00000000-0000-4000-8000-000000000000', true),  -- replace with real course_id
    set_config('app.bench_start_date', '2026-01-01', true),
    set_config('app.bench_end_date', '2026-12-31', true);

-- 2a. Person participation lock (PESSIMISTIC_WRITE serialization anchor)
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT p.person_id
FROM core.person p
WHERE p.person_id = current_setting('app.bench_person_id')::uuid
FOR UPDATE;

-- 2b. Student write -> EXISTS conflicting STAFF assignment (bounded student [start_date, end_date])
-- Note: V16 dropped course_id on course_staff_assignment, so join catalog.course_schedule.
-- Note: V55 partial index idx_course_staff_assignment_staff_active_period only covers assignment_status = 'ACTIVE';
--       inspect whether planner chooses course_schedule -> uk_course_staff_assignment_tenant_schedule_staff_type
--       or seq scan on course_staff_assignment for ('ACTIVE','PENDING','SUSPENDED','ENDED').
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT EXISTS (
    SELECT 1
    FROM training.course_staff_assignment csa
    JOIN catalog.course_schedule cs
      ON cs.tenant_id = csa.tenant_id
     AND cs.course_schedule_id = csa.course_schedule_id
    WHERE csa.tenant_id = current_setting('app.tenant_id')::uuid
      AND csa.staff_person_id = current_setting('app.bench_person_id')::uuid
      AND cs.course_id = ANY (ARRAY[current_setting('app.bench_course_id')::uuid])
      AND csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')
      AND csa.start_date <= current_setting('app.bench_end_date')::date
      AND (csa.end_date IS NULL OR csa.end_date >= current_setting('app.bench_start_date')::date)
) AS has_staff_conflict;

-- 2c. Staff write -> EXISTS conflicting STUDENT enrollment (bounded staff [start_date, end_date])
-- Expected plan: idx_student_enrollment_student_period on student_enrollment,
--                semi-join via uk_student_enrollment_schedule_tenant -> uk_course_schedule_tenant_id.
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT EXISTS (
    SELECT 1
    FROM training.student_enrollment e
    WHERE e.tenant_id = current_setting('app.tenant_id')::uuid
      AND e.student_person_id = current_setting('app.bench_person_id')::uuid
      AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
      AND e.start_date <= current_setting('app.bench_end_date')::date
      AND e.end_date >= current_setting('app.bench_start_date')::date
      AND EXISTS (
          SELECT 1
          FROM training.student_enrollment_schedule ses
          JOIN catalog.course_schedule cs
            ON cs.tenant_id = ses.tenant_id
           AND cs.course_schedule_id = ses.course_schedule_id
          WHERE ses.tenant_id = e.tenant_id
            AND ses.student_enrollment_id = e.student_enrollment_id
            AND cs.course_id = ANY (ARRAY[current_setting('app.bench_course_id')::uuid])
      )
) AS has_student_conflict_bounded;

-- 2d. Staff write -> EXISTS conflicting STUDENT enrollment (unbounded staff end_date IS NULL)
-- Only requires e.end_date >= :startDate.
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT EXISTS (
    SELECT 1
    FROM training.student_enrollment e
    WHERE e.tenant_id = current_setting('app.tenant_id')::uuid
      AND e.student_person_id = current_setting('app.bench_person_id')::uuid
      AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
      AND e.end_date >= current_setting('app.bench_start_date')::date
      AND EXISTS (
          SELECT 1
          FROM training.student_enrollment_schedule ses
          JOIN catalog.course_schedule cs
            ON cs.tenant_id = ses.tenant_id
           AND cs.course_schedule_id = ses.course_schedule_id
          WHERE ses.tenant_id = e.tenant_id
            AND ses.student_enrollment_id = e.student_enrollment_id
            AND cs.course_id = ANY (ARRAY[current_setting('app.bench_course_id')::uuid])
      )
) AS has_student_conflict_unbounded;

ROLLBACK;
