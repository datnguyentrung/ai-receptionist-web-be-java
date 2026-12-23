-- Read-only audit script: Legacy STUDENT vs STAFF role conflicts per (tenant_id, person_id, course_id)
--
-- Purpose:
--   Detect any pre-existing overlapping STUDENT enrollment and STAFF assignment pairs
--   for the same (tenant_id, person_id, course_id) without modifying any data.
--
-- Domain rules reflected here:
--   - Business key: (tenant_id, person_id, course_id)
--   - V16 dropped course_id from training.course_staff_assignment; course_id is resolved via catalog.course_schedule.
--   - STUDENT reserving statuses: ACTIVE, PENDING_START, COMPLETED, EXPIRED (CANCELLED does NOT reserve).
--     A STUDENT enrollment reserves its full [student_enrollment.start_date, student_enrollment.end_date]
--     regardless of student_enrollment_schedule.effective_to or link status.
--   - STAFF reserving statuses: ACTIVE, PENDING, SUSPENDED, ENDED (CANCELLED does NOT reserve).
--     A STAFF assignment reserves [course_staff_assignment.start_date, course_staff_assignment.end_date],
--     where end_date IS NULL is unbounded.
--   - Inclusive date overlap:
--       e.start_date <= csa.end_date (or csa.end_date IS NULL)
--       AND csa.start_date <= e.end_date
--
-- Usage:
--   Works in any SQL editor (Supabase SQL Editor, pgAdmin, DBeaver, psql).
--   Under V43 FORCE RLS, replace the placeholder UUID in set_config('app.tenant_id', ...)
--   with the target tenant UUID. (A role with BYPASSRLS may omit/ignore app.tenant_id
--   to audit across all tenants, though explicit tenant scoping is recommended.)

BEGIN;
SET TRANSACTION READ ONLY;

SELECT set_config('app.tenant_id', '00000000-0000-4000-8000-000000000001', true); -- replace with target tenant_id

-- 1. Summary count of conflicting pairs and distinct (tenant, person, course) tuples
WITH student_course_periods AS (
    SELECT DISTINCT
        e.tenant_id,
        e.student_person_id AS person_id,
        cs.course_id,
        e.student_enrollment_id,
        e.status AS enrollment_status,
        e.start_date AS student_start_date,
        e.end_date AS student_end_date
    FROM training.student_enrollment e
    JOIN training.student_enrollment_schedule ses
      ON ses.tenant_id = e.tenant_id
     AND ses.student_enrollment_id = e.student_enrollment_id
    JOIN catalog.course_schedule cs
      ON cs.tenant_id = ses.tenant_id
     AND cs.course_schedule_id = ses.course_schedule_id
    WHERE e.tenant_id = security.current_tenant_id()
      AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
),
staff_course_periods AS (
    SELECT
        csa.tenant_id,
        csa.staff_person_id AS person_id,
        cs.course_id,
        csa.course_staff_assignment_id,
        csa.course_schedule_id,
        csa.assignment_type,
        csa.assignment_status,
        csa.start_date AS staff_start_date,
        csa.end_date AS staff_end_date
    FROM training.course_staff_assignment csa
    JOIN catalog.course_schedule cs
      ON cs.tenant_id = csa.tenant_id
     AND cs.course_schedule_id = csa.course_schedule_id
    WHERE csa.tenant_id = security.current_tenant_id()
      AND csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')
),
conflicts AS (
    SELECT
        stu.tenant_id,
        stu.person_id,
        stu.course_id,
        stu.student_enrollment_id,
        stf.course_staff_assignment_id
    FROM student_course_periods stu
    JOIN staff_course_periods stf
      ON stf.tenant_id = stu.tenant_id
     AND stf.person_id = stu.person_id
     AND stf.course_id = stu.course_id
     AND stf.staff_start_date <= stu.student_end_date
     AND (stf.staff_end_date IS NULL OR stf.staff_end_date >= stu.student_start_date)
)
SELECT
    COUNT(*) AS conflicting_pair_count,
    COUNT(DISTINCT (tenant_id, person_id, course_id)) AS conflicting_person_course_count,
    COUNT(DISTINCT person_id) AS affected_person_count
FROM conflicts;

-- 2. Detailed list of overlapping STUDENT vs STAFF pairs
WITH student_course_periods AS (
    SELECT DISTINCT
        e.tenant_id,
        e.student_person_id AS person_id,
        cs.course_id,
        e.student_enrollment_id,
        e.status AS enrollment_status,
        e.start_date AS student_start_date,
        e.end_date AS student_end_date
    FROM training.student_enrollment e
    JOIN training.student_enrollment_schedule ses
      ON ses.tenant_id = e.tenant_id
     AND ses.student_enrollment_id = e.student_enrollment_id
    JOIN catalog.course_schedule cs
      ON cs.tenant_id = ses.tenant_id
     AND cs.course_schedule_id = ses.course_schedule_id
    WHERE e.tenant_id = security.current_tenant_id()
      AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
),
staff_course_periods AS (
    SELECT
        csa.tenant_id,
        csa.staff_person_id AS person_id,
        cs.course_id,
        csa.course_staff_assignment_id,
        csa.course_schedule_id,
        csa.assignment_type,
        csa.assignment_status,
        csa.start_date AS staff_start_date,
        csa.end_date AS staff_end_date
    FROM training.course_staff_assignment csa
    JOIN catalog.course_schedule cs
      ON cs.tenant_id = csa.tenant_id
     AND cs.course_schedule_id = csa.course_schedule_id
    WHERE csa.tenant_id = security.current_tenant_id()
      AND csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')
)
SELECT
    stu.tenant_id,
    stu.person_id,
    p.person_code,
    p.full_name,
    stu.course_id,
    c.name AS course_name,
    stu.student_enrollment_id,
    stu.enrollment_status,
    stu.student_start_date,
    stu.student_end_date,
    stf.course_staff_assignment_id,
    stf.course_schedule_id AS staff_course_schedule_id,
    stf.assignment_type,
    stf.assignment_status,
    stf.staff_start_date,
    stf.staff_end_date,
    GREATEST(stu.student_start_date, stf.staff_start_date) AS overlap_start_date,
    CASE
        WHEN stf.staff_end_date IS NULL THEN stu.student_end_date
        ELSE LEAST(stu.student_end_date, stf.staff_end_date)
    END AS overlap_end_date
FROM student_course_periods stu
JOIN staff_course_periods stf
  ON stf.tenant_id = stu.tenant_id
 AND stf.person_id = stu.person_id
 AND stf.course_id = stu.course_id
 AND stf.staff_start_date <= stu.student_end_date
 AND (stf.staff_end_date IS NULL OR stf.staff_end_date >= stu.student_start_date)
LEFT JOIN core.person p
  ON p.tenant_id = stu.tenant_id
 AND p.person_id = stu.person_id
LEFT JOIN catalog.course c
  ON c.tenant_id = stu.tenant_id
 AND c.course_id = stu.course_id
ORDER BY
    stu.tenant_id,
    stu.person_id,
    stu.course_id,
    overlap_start_date,
    stu.student_enrollment_id,
    stf.course_staff_assignment_id;

ROLLBACK;
