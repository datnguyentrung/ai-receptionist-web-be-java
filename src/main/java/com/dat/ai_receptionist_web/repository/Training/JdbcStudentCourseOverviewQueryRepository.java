package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.Belt;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Primary-DB JDBC projection adapter for student-in-course overview.
 * Uses the 2-data-query baseline (active packages + schedules flat projection,
 * independent monthly attendance aggregate) plus a single combined header &amp; access check.
 * All queries carry explicit {@code tenant_id} predicates aligned with V42 composite keys
 * and V43 FORCE RLS, and use sargable date ranges without wrapping indexed columns in functions.
 */
@Repository
@RequiredArgsConstructor
public class JdbcStudentCourseOverviewQueryRepository implements StudentCourseOverviewQueryRepository {

    static final String HEADER_AND_ACCESS_SQL = """
            SELECT
                c.course_id,
                c.name AS course_name,
                c.level AS course_level,
                c.status AS course_status,
                p.person_id,
                p.full_name,
                p.gender,
                p.person_code,
                p.current_belt,
                p.status AS person_status,
                p.face_image_path,
                (
                    :unrestricted = true
                    OR (:selfAllowed = true AND p.person_id = :activePersonId)
                    OR (
                        :dependentsAllowed = true
                        AND EXISTS (
                            SELECT 1
                            FROM core.user_person up
                            WHERE up.tenant_id = :tenantId
                              AND up.user_id = :userId
                              AND up.person_id = p.person_id
                              AND up.relationship_type = :guardianType
                              AND up.active = true
                        )
                    )
                    OR (
                        :assignedCoursesAllowed = true
                        AND EXISTS (
                            SELECT 1
                            FROM training.course_staff_assignment csa
                            JOIN catalog.course_schedule cs_a
                              ON cs_a.tenant_id = csa.tenant_id
                             AND cs_a.course_schedule_id = csa.course_schedule_id
                            WHERE csa.tenant_id = :tenantId
                              AND csa.staff_person_id = :activePersonId
                              AND cs_a.course_id = c.course_id
                              AND csa.assignment_status IN ('ACTIVE', 'ENDED')
                              AND (
                                  (csa.start_date <= :asOfDate
                                   AND (csa.end_date IS NULL OR csa.end_date >= :asOfDate))
                                  OR (csa.start_date <= :monthEnd
                                   AND (csa.end_date IS NULL OR csa.end_date >= :monthStart))
                              )
                        )
                    )
                ) AS can_read
            FROM catalog.course c
            JOIN core.person p
              ON p.tenant_id = c.tenant_id
             AND p.person_id = :personId
            WHERE c.tenant_id = :tenantId
              AND c.course_id = :courseId
            """;

    static final String ACTIVE_PACKAGES_WITH_SCHEDULES_SQL = """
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
                b.address AS branch_address,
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
             AND (ses.effective_from IS NULL OR ses.effective_from <= :asOfDate)
             AND (ses.effective_to IS NULL OR ses.effective_to >= :asOfDate)
             AND EXISTS (
                 SELECT 1
                 FROM catalog.course_schedule cs_f
                 WHERE cs_f.tenant_id = ses.tenant_id
                   AND cs_f.course_schedule_id = ses.course_schedule_id
                   AND cs_f.course_id = :courseId
                   AND cs_f.status = 'ACTIVE'
                   AND cs_f.start_date <= :asOfDate
                   AND (cs_f.end_date IS NULL OR cs_f.end_date >= :asOfDate)
             )
            LEFT JOIN catalog.course_schedule cs
              ON cs.tenant_id = ses.tenant_id
             AND cs.course_schedule_id = ses.course_schedule_id
            LEFT JOIN core.branch b
              ON b.tenant_id = cs.tenant_id
             AND b.branch_id = cs.branch_id
            WHERE e.tenant_id = :tenantId
              AND e.student_person_id = :personId
              AND e.status = 'ACTIVE'
              AND e.start_date <= :asOfDate
              AND e.end_date >= :asOfDate
              AND EXISTS (
                  SELECT 1
                  FROM training.student_enrollment_schedule ses_chk
                  JOIN catalog.course_schedule cs_chk
                    ON cs_chk.tenant_id = ses_chk.tenant_id
                   AND cs_chk.course_schedule_id = ses_chk.course_schedule_id
                  WHERE ses_chk.tenant_id = e.tenant_id
                    AND ses_chk.student_enrollment_id = e.student_enrollment_id
                    AND cs_chk.course_id = :courseId
              )
            ORDER BY
                e.start_date DESC,
                e.end_date DESC,
                e.student_enrollment_id ASC,
                cs.weekday ASC NULLS LAST,
                cs.start_time ASC NULLS LAST,
                cs.course_schedule_id ASC NULLS LAST
            """;

    static final String MONTHLY_ATTENDANCE_STATS_SQL = """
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
            WHERE sa.tenant_id = :tenantId
              AND sa.person_id = :personId
              AND s.course_id = :courseId
              AND s.session_date >= :monthStart
              AND s.session_date < :nextMonthStart
              AND (
                  :unrestricted = true
                  OR (:selfAllowed = true AND sa.person_id = :activePersonId)
                  OR (
                      :dependentsAllowed = true
                      AND EXISTS (
                          SELECT 1
                          FROM core.user_person up
                          WHERE up.tenant_id = :tenantId
                            AND up.user_id = :userId
                            AND up.person_id = sa.person_id
                            AND up.relationship_type = :guardianType
                            AND up.active = true
                      )
                  )
                  OR (
                      :assignedCoursesAllowed = true
                      AND EXISTS (
                          SELECT 1
                          FROM training.course_staff_assignment csa
                          JOIN catalog.course_schedule cs_a
                            ON cs_a.tenant_id = csa.tenant_id
                           AND cs_a.course_schedule_id = csa.course_schedule_id
                          WHERE csa.tenant_id = :tenantId
                            AND csa.staff_person_id = :activePersonId
                            AND cs_a.course_id = s.course_id
                            AND csa.start_date <= s.session_date
                            AND (csa.end_date IS NULL OR csa.end_date >= s.session_date)
                            AND csa.assignment_status IN ('ACTIVE', 'ENDED')
                      )
                  )
              )
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public Optional<HeaderRow> findHeaderAndAccess(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate asOfDate,
            LocalDate monthStart,
            LocalDate monthEnd,
            AccessContext context,
            TrainingAccessScope scope
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("courseId", courseId)
                .addValue("personId", personId)
                .addValue("asOfDate", Date.valueOf(asOfDate))
                .addValue("monthStart", Date.valueOf(monthStart))
                .addValue("monthEnd", Date.valueOf(monthEnd))
                .addValue("unrestricted", scope.unrestricted())
                .addValue("selfAllowed", scope.self() && context.activePersonId() != null)
                .addValue("dependentsAllowed", scope.dependents() && context.userId() != null)
                .addValue("assignedCoursesAllowed", scope.assignedCourses() && context.activePersonId() != null)
                .addValue("userId", context.userId())
                .addValue("activePersonId", context.activePersonId())
                .addValue("guardianType", RelationshipType.GUARDIAN.name());

        List<HeaderRow> rows = jdbcTemplate.query(HEADER_AND_ACCESS_SQL, params, (rs, rowNum) -> mapHeader(rs));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<ActivePackageScheduleRow> findActivePackagesWithSchedules(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate asOfDate
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("courseId", courseId)
                .addValue("personId", personId)
                .addValue("asOfDate", Date.valueOf(asOfDate));

        return jdbcTemplate.query(ACTIVE_PACKAGES_WITH_SCHEDULES_SQL, params, (rs, rowNum) -> mapPackageSchedule(rs));
    }

    @Override
    public MonthlyAttendanceStatsRow summarizeMonthlyAttendance(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate monthStart,
            LocalDate nextMonthStart,
            AccessContext context,
            TrainingAccessScope scope
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", tenantId)
                .addValue("courseId", courseId)
                .addValue("personId", personId)
                .addValue("monthStart", Date.valueOf(monthStart))
                .addValue("nextMonthStart", Date.valueOf(nextMonthStart))
                .addValue("unrestricted", scope.unrestricted())
                .addValue("selfAllowed", scope.self() && context.activePersonId() != null)
                .addValue("dependentsAllowed", scope.dependents() && context.userId() != null)
                .addValue("assignedCoursesAllowed", scope.assignedCourses() && context.activePersonId() != null)
                .addValue("userId", context.userId())
                .addValue("activePersonId", context.activePersonId())
                .addValue("guardianType", RelationshipType.GUARDIAN.name());

        MonthlyAttendanceStatsRow row = jdbcTemplate.queryForObject(
                MONTHLY_ATTENDANCE_STATS_SQL,
                params,
                (rs, rowNum) -> new MonthlyAttendanceStatsRow(
                        rs.getLong("total_records"),
                        rs.getLong("present_count"),
                        rs.getLong("absent_count"),
                        rs.getLong("excused_count"),
                        rs.getLong("makeup_count"),
                        rs.getLong("late_count")
                )
        );
        return row == null ? MonthlyAttendanceStatsRow.empty() : row;
    }

    private static HeaderRow mapHeader(ResultSet rs) throws SQLException {
        return new HeaderRow(
                rs.getObject("course_id", UUID.class),
                rs.getString("course_name"),
                parseEnum(ScheduleLevel.class, rs.getString("course_level")),
                parseEnum(CourseStatus.class, rs.getString("course_status")),
                rs.getObject("person_id", UUID.class),
                rs.getString("full_name"),
                rs.getObject("gender", Boolean.class),
                rs.getString("person_code"),
                parseEnum(Belt.class, rs.getString("current_belt")),
                parseEnum(PersonStatus.class, rs.getString("person_status")),
                rs.getString("face_image_path"),
                rs.getBoolean("can_read")
        );
    }

    private static ActivePackageScheduleRow mapPackageSchedule(ResultSet rs) throws SQLException {
        UUID scheduleId = rs.getObject("course_schedule_id", UUID.class);
        Long branchId = rs.getObject("branch_id", Long.class);
        return new ActivePackageScheduleRow(
                rs.getObject("student_enrollment_id", UUID.class),
                rs.getObject("course_purchase_id", UUID.class),
                rs.getObject("training_plan_id", UUID.class),
                rs.getInt("duration_months"),
                rs.getInt("included_session_count"),
                rs.getInt("required_sessions_per_week"),
                rs.getInt("standard_sessions_per_week"),
                parseEnum(StudentEnrollmentStatus.class, rs.getString("enrollment_status")),
                toLocalDate(rs.getDate("start_date")),
                toLocalDate(rs.getDate("end_date")),
                scheduleId,
                branchId,
                rs.getString("branch_name"),
                rs.getString("branch_address"),
                parseEnum(Weekday.class, rs.getString("weekday")),
                toLocalTime(rs.getTime("start_time")),
                toLocalTime(rs.getTime("end_time")),
                parseEnum(SessionType.class, rs.getString("session_type")),
                parseEnum(ScheduleStatus.class, rs.getString("schedule_status")),
                toLocalDate(rs.getDate("effective_from")),
                toLocalDate(rs.getDate("effective_to"))
        );
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private static LocalTime toLocalTime(Time time) {
        return time == null ? null : time.toLocalTime();
    }
}
