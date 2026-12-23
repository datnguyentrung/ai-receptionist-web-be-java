package com.dat.ai_receptionist_web.service.Training.policy;

import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.service.Training.policy.ParticipationRoleConflictPolicy.ParticipationKey;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParticipationRoleConflictPolicyTest {

    private static final UUID TENANT_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID TENANT_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PERSON_A = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID PERSON_B = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID COURSE_A = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID COURSE_B = UUID.fromString("66666666-6666-4666-8666-666666666666");

    @Test
    void reservesStudentRoleForEveryNonCancelledStatus() {
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(StudentEnrollmentStatus.ACTIVE)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(StudentEnrollmentStatus.PENDING_START)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(StudentEnrollmentStatus.COMPLETED)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(StudentEnrollmentStatus.EXPIRED)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(StudentEnrollmentStatus.CANCELLED)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.reservesStudentRole(null)).isFalse();
    }

    @Test
    void reservesStaffRoleForEveryNonCancelledStatus() {
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(CourseStaffAssignmentStatus.ACTIVE)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(CourseStaffAssignmentStatus.PENDING)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(CourseStaffAssignmentStatus.SUSPENDED)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(CourseStaffAssignmentStatus.ENDED)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(CourseStaffAssignmentStatus.CANCELLED)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.reservesStaffRole(null)).isFalse();
    }

    @Test
    void intervalsOverlapIsInclusiveOnBoundaryAndSupportsUnboundedStaffEnd() {
        LocalDate jan01 = LocalDate.of(2026, 1, 1);
        LocalDate jan31 = LocalDate.of(2026, 1, 31);
        LocalDate feb01 = LocalDate.of(2026, 2, 1);
        LocalDate feb28 = LocalDate.of(2026, 2, 28);

        // Same boundary day conflicts (inclusive)
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, jan31, feb28)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan31, feb28, jan01, jan31)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan31, jan31, jan31, jan31)).isTrue();

        // Adjacent non-overlapping intervals (endDate + 1 day) do not conflict
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, feb01, feb28)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(feb01, feb28, jan01, jan31)).isFalse();

        // Unbounded staffEnd == null
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, jan01, null)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, jan31, null)).isTrue();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, feb01, null)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(feb01, feb28, jan01, null)).isTrue();

        // Null or inverted ranges never overlap
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(null, jan31, jan01, feb28)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, null, jan01, feb28)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, null, feb28)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(feb01, jan31, jan01, feb28)).isFalse();
        assertThat(ParticipationRoleConflictPolicy.intervalsOverlap(jan01, jan31, feb28, feb01)).isFalse();
    }

    @Test
    void conflictsRequiresMatchingBusinessKeyReservingStatusesAndOverlap() {
        ParticipationKey key = new ParticipationKey(TENANT_A, PERSON_A, COURSE_A);
        LocalDate start = LocalDate.of(2026, 3, 1);
        LocalDate end = LocalDate.of(2026, 3, 31);

        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.ACTIVE,
                key, start, null, CourseStaffAssignmentStatus.SUSPENDED
        )).isTrue();

        // Different tenant, person, or course
        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.ACTIVE,
                new ParticipationKey(TENANT_B, PERSON_A, COURSE_A), start, end, CourseStaffAssignmentStatus.ACTIVE
        )).isFalse();
        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.ACTIVE,
                new ParticipationKey(TENANT_A, PERSON_B, COURSE_A), start, end, CourseStaffAssignmentStatus.ACTIVE
        )).isFalse();
        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.ACTIVE,
                new ParticipationKey(TENANT_A, PERSON_A, COURSE_B), start, end, CourseStaffAssignmentStatus.ACTIVE
        )).isFalse();

        // Non-reserving statuses
        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.CANCELLED,
                key, start, end, CourseStaffAssignmentStatus.ACTIVE
        )).isFalse();
        assertThat(ParticipationRoleConflictPolicy.conflicts(
                key, start, end, StudentEnrollmentStatus.ACTIVE,
                key, start, end, CourseStaffAssignmentStatus.CANCELLED
        )).isFalse();
    }

    @Test
    void throwConflictRaisesHttp409CourseParticipationRoleConflict() {
        assertThat(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(ParticipationRoleConflictPolicy::throwConflict)
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT);
                    assertThat(apiEx.getErrorCode().status()).isEqualTo(HttpStatus.CONFLICT);
                });
    }
}
