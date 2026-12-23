package com.dat.ai_receptionist_web.repository.Training;

import java.time.LocalDate;
import java.util.Collection;
import java.util.UUID;

/**
 * Projection / EXISTS query repository for detecting cross-role participation conflicts
 * (STUDENT vs STAFF) on the same {@code (tenantId, personId, courseId)} with overlapping dates.
 */
public interface ParticipationRoleConflictQueryRepository {

    /**
     * Returns {@code true} if the person holds any reserving staff assignment
     * ({@code ACTIVE, PENDING, SUSPENDED, ENDED}) on any of {@code courseIds}
     * within {@code tenantId} whose date range inclusively overlaps {@code [startDate, endDate]}.
     */
    boolean existsConflictingStaffAssignment(
            UUID tenantId,
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate
    );

    /**
     * Returns {@code true} if the person holds any reserving student enrollment
     * ({@code ACTIVE, PENDING_START, COMPLETED, EXPIRED}) linked to any of {@code courseIds}
     * within {@code tenantId} whose full enrollment date range {@code [e.start_date, e.end_date]}
     * inclusively overlaps {@code [startDate, endDate]} (where {@code endDate == null} is unbounded).
     */
    boolean existsConflictingStudentEnrollment(
            UUID tenantId,
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate
    );
}
