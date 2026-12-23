package com.dat.ai_receptionist_web.service.Training.policy;

import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;

import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Pure domain policy governing mutual exclusion between STUDENT and STAFF
 * participation roles for the same business key {@code (tenantId, personId, courseId)}
 * across inclusively overlapping date ranges.
 */
public final class ParticipationRoleConflictPolicy {

    /**
     * Student enrollment statuses that reserve the STUDENT role over {@code [startDate, endDate]}.
     * Only {@link StudentEnrollmentStatus#CANCELLED} does not reserve.
     */
    public static final Set<StudentEnrollmentStatus> RESERVING_STUDENT_STATUSES =
            Collections.unmodifiableSet(EnumSet.of(
                    StudentEnrollmentStatus.ACTIVE,
                    StudentEnrollmentStatus.PENDING_START,
                    StudentEnrollmentStatus.COMPLETED,
                    StudentEnrollmentStatus.EXPIRED
            ));

    /**
     * Course staff assignment statuses that reserve the STAFF role over {@code [startDate, endDate]}.
     * Only {@link CourseStaffAssignmentStatus#CANCELLED} does not reserve.
     */
    public static final Set<CourseStaffAssignmentStatus> RESERVING_STAFF_STATUSES =
            Collections.unmodifiableSet(EnumSet.of(
                    CourseStaffAssignmentStatus.ACTIVE,
                    CourseStaffAssignmentStatus.PENDING,
                    CourseStaffAssignmentStatus.SUSPENDED,
                    CourseStaffAssignmentStatus.ENDED
            ));

    private ParticipationRoleConflictPolicy() {
    }

    /**
     * Business key identifying a person's participation in a course within a tenant.
     */
    public record ParticipationKey(UUID tenantId, UUID personId, UUID courseId) {
        public boolean isComplete() {
            return tenantId != null && personId != null && courseId != null;
        }
    }

    public static boolean reservesStudentRole(StudentEnrollmentStatus status) {
        return status != null && RESERVING_STUDENT_STATUSES.contains(status);
    }

    public static boolean reservesStaffRole(CourseStaffAssignmentStatus status) {
        return status != null && RESERVING_STAFF_STATUSES.contains(status);
    }

    /**
     * Checks inclusive date overlap between a student interval and a staff interval:
     * {@code studentStart <= staffEnd && staffStart <= studentEnd}, where {@code staffEnd == null}
     * represents an unbounded upper date.
     */
    public static boolean intervalsOverlap(
            LocalDate studentStart,
            LocalDate studentEnd,
            LocalDate staffStart,
            LocalDate staffEnd
    ) {
        if (studentStart == null || studentEnd == null || staffStart == null) {
            return false;
        }
        if (studentEnd.isBefore(studentStart)) {
            return false;
        }
        if (staffEnd != null && staffEnd.isBefore(staffStart)) {
            return false;
        }
        boolean studentStartsOnOrBeforeStaffEnd = staffEnd == null || !studentStart.isAfter(staffEnd);
        boolean staffStartsOnOrBeforeStudentEnd = !staffStart.isAfter(studentEnd);
        return studentStartsOnOrBeforeStaffEnd && staffStartsOnOrBeforeStudentEnd;
    }

    /**
     * Evaluates whether a student participation and a staff participation conflict under this policy.
     */
    public static boolean conflicts(
            ParticipationKey studentKey,
            LocalDate studentStart,
            LocalDate studentEnd,
            StudentEnrollmentStatus studentStatus,
            ParticipationKey staffKey,
            LocalDate staffStart,
            LocalDate staffEnd,
            CourseStaffAssignmentStatus staffStatus
    ) {
        if (studentKey == null || staffKey == null || !studentKey.isComplete() || !studentKey.equals(staffKey)) {
            return false;
        }
        if (!reservesStudentRole(studentStatus) || !reservesStaffRole(staffStatus)) {
            return false;
        }
        return intervalsOverlap(studentStart, studentEnd, staffStart, staffEnd);
    }

    public static ApiException conflictException() {
        return new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT);
    }

    public static void throwConflict() {
        throw conflictException();
    }
}
