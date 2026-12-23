package com.dat.ai_receptionist_web.repository.Training;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StudentCourseOverviewQueryContractTest {

    @Test
    void headerAndAccessSqlEnforcesTenantAndReadScope() {
        String sql = JdbcStudentCourseOverviewQueryRepository.HEADER_AND_ACCESS_SQL;

        assertThat(sql)
                .contains("c.tenant_id = :tenantId")
                .contains("p.tenant_id = c.tenant_id")
                .contains("up.tenant_id = :tenantId")
                .contains("csa.tenant_id = :tenantId")
                .contains("cs_a.tenant_id = csa.tenant_id")
                .contains("csa.assignment_status IN ('ACTIVE', 'ENDED')")
                .doesNotContainIgnoringCase("wallet")
                .doesNotContainIgnoringCase("limit 1");
    }

    @Test
    void activePackagesSqlUsesExistsAndLeftJoinWithoutLimitOne() {
        String sql = JdbcStudentCourseOverviewQueryRepository.ACTIVE_PACKAGES_WITH_SCHEDULES_SQL;

        assertThat(sql)
                .contains("e.tenant_id = :tenantId")
                .contains("e.status = 'ACTIVE'")
                .contains("e.start_date <= :asOfDate")
                .contains("e.end_date >= :asOfDate")
                .contains("LEFT JOIN training.student_enrollment_schedule ses")
                .contains("ses.status = 'ACTIVE'")
                .contains("cs_f.status = 'ACTIVE'")
                .contains("EXISTS (")
                .doesNotContainIgnoringCase("limit 1")
                .doesNotContainIgnoringCase("wallet")
                .doesNotContainIgnoringCase("evaluation_status");
    }

    @Test
    void monthlyAttendanceStatsSqlUsesSargableDatesAndPerSessionCoachScope() {
        String sql = JdbcStudentCourseOverviewQueryRepository.MONTHLY_ATTENDANCE_STATS_SQL;

        assertThat(sql)
                .contains("sa.tenant_id = :tenantId")
                .contains("sa.person_id = :personId")
                .contains("s.tenant_id = sa.tenant_id")
                .contains("s.course_id = :courseId")
                .contains("s.session_date >= :monthStart")
                .contains("s.session_date < :nextMonthStart")
                .contains("csa.start_date <= s.session_date")
                .contains("csa.end_date >= s.session_date")
                .contains("csa.assignment_status IN ('ACTIVE', 'ENDED')")
                .doesNotContainIgnoringCase("EXTRACT(")
                .doesNotContainIgnoringCase("DATE_TRUNC(")
                .doesNotContainIgnoringCase("student_enrollment_id =")
                .doesNotContainIgnoringCase("evaluation_status")
                .doesNotContainIgnoringCase("limit 1");
    }
}
