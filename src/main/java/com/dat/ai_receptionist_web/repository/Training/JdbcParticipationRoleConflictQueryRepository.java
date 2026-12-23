package com.dat.ai_receptionist_web.repository.Training;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Primary-DB JDBC EXISTS adapter for cross-role participation conflict checks.
 * All queries include explicit {@code tenant_id} predicates aligned with composite keys and FORCE RLS,
 * batch all distinct {@code courseIds} into a single {@code IN (:courseIds)} predicate,
 * and use sargable date comparisons without wrapping indexed columns in functions.
 */
@Repository
@RequiredArgsConstructor
public class JdbcParticipationRoleConflictQueryRepository implements ParticipationRoleConflictQueryRepository {

    static final String EXISTS_CONFLICTING_STAFF_ASSIGNMENT_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM training.course_staff_assignment csa
                JOIN catalog.course_schedule cs
                  ON cs.tenant_id = csa.tenant_id
                 AND cs.course_schedule_id = csa.course_schedule_id
                WHERE csa.tenant_id = :tenantId
                  AND csa.staff_person_id = :personId
                  AND cs.course_id IN (:courseIds)
                  AND csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')
                  AND csa.start_date <= :endDate
                  AND (csa.end_date IS NULL OR csa.end_date >= :startDate)
            )
            """;

    static final String EXISTS_CONFLICTING_STUDENT_ENROLLMENT_BOUNDED_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM training.student_enrollment e
                WHERE e.tenant_id = :tenantId
                  AND e.student_person_id = :personId
                  AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
                  AND e.start_date <= :endDate
                  AND e.end_date >= :startDate
                  AND EXISTS (
                      SELECT 1
                      FROM training.student_enrollment_schedule ses
                      JOIN catalog.course_schedule cs
                        ON cs.tenant_id = ses.tenant_id
                       AND cs.course_schedule_id = ses.course_schedule_id
                      WHERE ses.tenant_id = e.tenant_id
                        AND ses.student_enrollment_id = e.student_enrollment_id
                        AND cs.course_id IN (:courseIds)
                  )
            )
            """;

    static final String EXISTS_CONFLICTING_STUDENT_ENROLLMENT_UNBOUNDED_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM training.student_enrollment e
                WHERE e.tenant_id = :tenantId
                  AND e.student_person_id = :personId
                  AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
                  AND e.end_date >= :startDate
                  AND EXISTS (
                      SELECT 1
                      FROM training.student_enrollment_schedule ses
                      JOIN catalog.course_schedule cs
                        ON cs.tenant_id = ses.tenant_id
                       AND cs.course_schedule_id = ses.course_schedule_id
                      WHERE ses.tenant_id = e.tenant_id
                        AND ses.student_enrollment_id = e.student_enrollment_id
                        AND cs.course_id IN (:courseIds)
                  )
            )
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public boolean existsConflictingStaffAssignment(
            UUID tenantId,
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate
    ) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(personId, "personId must not be null");
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (distinctCourseIds.isEmpty() || startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return false;
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("personId", personId)
                .addValue("courseIds", distinctCourseIds)
                .addValue("startDate", Date.valueOf(startDate))
                .addValue("endDate", Date.valueOf(endDate));

        Boolean exists = jdbcTemplate.queryForObject(EXISTS_CONFLICTING_STAFF_ASSIGNMENT_SQL, params, Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public boolean existsConflictingStudentEnrollment(
            UUID tenantId,
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate
    ) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(personId, "personId must not be null");
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (distinctCourseIds.isEmpty() || startDate == null || (endDate != null && endDate.isBefore(startDate))) {
            return false;
        }

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("personId", personId)
                .addValue("courseIds", distinctCourseIds)
                .addValue("startDate", Date.valueOf(startDate));

        String sql;
        if (endDate != null) {
            params.addValue("endDate", Date.valueOf(endDate));
            sql = EXISTS_CONFLICTING_STUDENT_ENROLLMENT_BOUNDED_SQL;
        } else {
            sql = EXISTS_CONFLICTING_STUDENT_ENROLLMENT_UNBOUNDED_SQL;
        }

        Boolean exists = jdbcTemplate.queryForObject(sql, params, Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    private static Set<UUID> normalizeDistinctIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        Set<UUID> distinct = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id != null) {
                distinct.add(id);
            }
        }
        return distinct;
    }
}
