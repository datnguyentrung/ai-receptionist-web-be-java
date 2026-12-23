package com.dat.ai_receptionist_web.repository.Training;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParticipationRoleConflictQueryContractTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID PERSON_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID COURSE_1 = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID COURSE_2 = UUID.fromString("00000000-0000-4000-8000-000000000020");

    @Mock
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Test
    void staffConflictSqlEnforcesTenantBatchCourseIdsReservingStatusesAndSargableDates() {
        String sql = JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STAFF_ASSIGNMENT_SQL;

        assertThat(sql)
                .contains("SELECT EXISTS (")
                .contains("FROM training.course_staff_assignment csa")
                .contains("JOIN catalog.course_schedule cs")
                .contains("cs.tenant_id = csa.tenant_id")
                .contains("cs.course_schedule_id = csa.course_schedule_id")
                .contains("csa.tenant_id = :tenantId")
                .contains("csa.staff_person_id = :personId")
                .contains("cs.course_id IN (:courseIds)")
                .contains("csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')")
                .contains("csa.start_date <= :endDate")
                .contains("(csa.end_date IS NULL OR csa.end_date >= :startDate)")
                .doesNotContainIgnoringCase("DATE_TRUNC(")
                .doesNotContainIgnoringCase("EXTRACT(")
                .doesNotContainIgnoringCase("COALESCE(");
    }

    @Test
    void studentConflictBoundedSqlChecksFullEnrollmentPeriodAndReservingStatuses() {
        String sql = JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STUDENT_ENROLLMENT_BOUNDED_SQL;

        assertThat(sql)
                .contains("SELECT EXISTS (")
                .contains("FROM training.student_enrollment e")
                .contains("e.tenant_id = :tenantId")
                .contains("e.student_person_id = :personId")
                .contains("e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')")
                .contains("e.start_date <= :endDate")
                .contains("e.end_date >= :startDate")
                .contains("FROM training.student_enrollment_schedule ses")
                .contains("JOIN catalog.course_schedule cs")
                .contains("cs.tenant_id = ses.tenant_id")
                .contains("ses.tenant_id = e.tenant_id")
                .contains("ses.student_enrollment_id = e.student_enrollment_id")
                .contains("cs.course_id IN (:courseIds)")
                .doesNotContainIgnoringCase("effective_to")
                .doesNotContainIgnoringCase("effective_from")
                .doesNotContainIgnoringCase("DATE_TRUNC(")
                .doesNotContainIgnoringCase("EXTRACT(");
    }

    @Test
    void studentConflictUnboundedSqlOmitsEndDateUpperBoundAndChecksFullEnrollmentPeriod() {
        String sql = JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STUDENT_ENROLLMENT_UNBOUNDED_SQL;

        assertThat(sql)
                .contains("SELECT EXISTS (")
                .contains("e.tenant_id = :tenantId")
                .contains("e.student_person_id = :personId")
                .contains("e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')")
                .contains("e.end_date >= :startDate")
                .contains("cs.course_id IN (:courseIds)")
                .doesNotContain(":endDate")
                .doesNotContainIgnoringCase("effective_to")
                .doesNotContainIgnoringCase("effective_from");
    }

    @Test
    void repositoryDeduplicatesCourseIdsAndShortCircuitsEmptyInput() {
        JdbcParticipationRoleConflictQueryRepository repo =
                new JdbcParticipationRoleConflictQueryRepository(jdbcTemplate);
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);

        assertThat(repo.existsConflictingStaffAssignment(TENANT_ID, PERSON_ID, List.of(), start, end)).isFalse();
        assertThat(repo.existsConflictingStudentEnrollment(TENANT_ID, PERSON_ID, null, start, null)).isFalse();
        verifyNoInteractions(jdbcTemplate);

        when(jdbcTemplate.queryForObject(
                eq(JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STAFF_ASSIGNMENT_SQL),
                any(MapSqlParameterSource.class),
                eq(Boolean.class)
        )).thenReturn(Boolean.TRUE);

        boolean conflict = repo.existsConflictingStaffAssignment(
                TENANT_ID, PERSON_ID, Arrays.asList(COURSE_1, null, COURSE_2, COURSE_1), start, end);
        assertThat(conflict).isTrue();

        ArgumentCaptor<MapSqlParameterSource> captor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).queryForObject(
                eq(JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STAFF_ASSIGNMENT_SQL),
                captor.capture(),
                eq(Boolean.class)
        );
        assertThat(captor.getValue().getValue("tenantId")).isEqualTo(TENANT_ID);
        assertThat(captor.getValue().getValue("personId")).isEqualTo(PERSON_ID);
        assertThat(captor.getValue().getValue("courseIds")).isEqualTo(Set.of(COURSE_1, COURSE_2));
        assertThat(captor.getValue().getValue("startDate")).isEqualTo(Date.valueOf(start));
        assertThat(captor.getValue().getValue("endDate")).isEqualTo(Date.valueOf(end));
    }

    @Test
    void repositorySelectsBoundedVsUnboundedStudentEnrollmentSql() {
        JdbcParticipationRoleConflictQueryRepository repo =
                new JdbcParticipationRoleConflictQueryRepository(jdbcTemplate);
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);

        when(jdbcTemplate.queryForObject(
                eq(JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STUDENT_ENROLLMENT_BOUNDED_SQL),
                any(MapSqlParameterSource.class),
                eq(Boolean.class)
        )).thenReturn(Boolean.FALSE);
        when(jdbcTemplate.queryForObject(
                eq(JdbcParticipationRoleConflictQueryRepository.EXISTS_CONFLICTING_STUDENT_ENROLLMENT_UNBOUNDED_SQL),
                any(MapSqlParameterSource.class),
                eq(Boolean.class)
        )).thenReturn(Boolean.TRUE);

        assertThat(repo.existsConflictingStudentEnrollment(TENANT_ID, PERSON_ID, List.of(COURSE_1), start, end))
                .isFalse();
        assertThat(repo.existsConflictingStudentEnrollment(TENANT_ID, PERSON_ID, List.of(COURSE_1), start, null))
                .isTrue();
    }
}
