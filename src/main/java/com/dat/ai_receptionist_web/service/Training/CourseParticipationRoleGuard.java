package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.ParticipationRoleConflictQueryRepository;
import com.dat.ai_receptionist_web.service.Training.policy.ParticipationRoleConflictPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Application-layer concurrency guard enforcing mutual exclusion between STUDENT and STAFF
 * participation roles for the same {@code (tenantId, personId, courseId)} over overlapping dates.
 *
 * <p>Concurrency contract:
 * <ul>
 *   <li>Must execute inside an active Spring-managed transaction using {@code READ COMMITTED}
 *       (or database default, which is {@code READ COMMITTED} on PostgreSQL). Snapshot isolation
 *       ({@code REPEATABLE READ} / {@code SERIALIZABLE}) is rejected because a snapshot taken
 *       before acquiring the row lock would hide rows committed by the previous lock holder.</li>
 *   <li>Acquires {@code PESSIMISTIC_WRITE} row locks on {@code core.person} in ascending canonical
 *       UUID order to serialize concurrent cross-role writes without deadlocks.</li>
 *   <li>Callers that mutate an existing parent entity should call {@link #lockPersons(Collection)},
 *       re-read the mutable parent entity after acquiring the lock, and then invoke
 *       {@link #checkNoStaffConflictForStudent} or {@link #checkNoStudentConflictForStaff}.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class CourseParticipationRoleGuard {

    private static final Comparator<UUID> CANONICAL_UUID_ORDER = Comparator.comparing(UUID::toString);

    private final PersonRepository personRepository;
    private final ParticipationRoleConflictQueryRepository conflictQueryRepository;

    /**
     * Acquires {@code PESSIMISTIC_WRITE} locks on the given person rows in ascending canonical UUID order.
     */
    public void lockPersons(Collection<UUID> personIds) {
        requireCompatibleTransaction();
        if (personIds == null || personIds.isEmpty()) {
            return;
        }
        List<UUID> sortedDistinctIds = personIds.stream()
                .filter(id -> id != null)
                .distinct()
                .sorted(CANONICAL_UUID_ORDER)
                .toList();
        for (UUID personId : sortedDistinctIds) {
            personRepository.lockForParticipation(personId);
        }
    }

    /**
     * Acquires a {@code PESSIMISTIC_WRITE} lock on a single person row.
     */
    public void lockPerson(UUID personId) {
        requireCompatibleTransaction();
        if (personId != null) {
            personRepository.lockForParticipation(personId);
        }
    }

    /**
     * Locks {@code personId} and asserts that no reserving staff assignment conflicts with
     * the candidate student participation over {@code [startDate, endDate]}.
     */
    public void assertNoStaffConflictForStudent(
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate,
            StudentEnrollmentStatus status
    ) {
        if (!ParticipationRoleConflictPolicy.reservesStudentRole(status)) {
            return;
        }
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (personId == null || distinctCourseIds.isEmpty() || startDate == null || endDate == null) {
            return;
        }
        lockPerson(personId);
        checkNoStaffConflictForStudent(personId, distinctCourseIds, startDate, endDate, status);
    }

    /**
     * Checks that no reserving staff assignment conflicts with the candidate student participation.
     * Caller MUST have already locked {@code personId} via {@link #lockPersons(Collection)} or
     * {@link #lockPerson(UUID)} in the current transaction.
     */
    public void checkNoStaffConflictForStudent(
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate,
            StudentEnrollmentStatus status
    ) {
        if (!ParticipationRoleConflictPolicy.reservesStudentRole(status)) {
            return;
        }
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (personId == null || distinctCourseIds.isEmpty() || startDate == null || endDate == null) {
            return;
        }
        requireCompatibleTransaction();
        UUID tenantId = TenantContext.requireTenantId();
        if (conflictQueryRepository.existsConflictingStaffAssignment(
                tenantId, personId, distinctCourseIds, startDate, endDate)) {
            ParticipationRoleConflictPolicy.throwConflict();
        }
    }

    /**
     * Locks {@code personId} and asserts that no reserving student enrollment conflicts with
     * the candidate staff participation over {@code [startDate, endDate]} ({@code endDate == null} unbounded).
     */
    public void assertNoStudentConflictForStaff(
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate,
            CourseStaffAssignmentStatus status
    ) {
        if (!ParticipationRoleConflictPolicy.reservesStaffRole(status)) {
            return;
        }
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (personId == null || distinctCourseIds.isEmpty() || startDate == null) {
            return;
        }
        lockPerson(personId);
        checkNoStudentConflictForStaff(personId, distinctCourseIds, startDate, endDate, status);
    }

    /**
     * Checks that no reserving student enrollment conflicts with the candidate staff participation.
     * Caller MUST have already locked {@code personId} via {@link #lockPersons(Collection)} or
     * {@link #lockPerson(UUID)} in the current transaction.
     */
    public void checkNoStudentConflictForStaff(
            UUID personId,
            Collection<UUID> courseIds,
            LocalDate startDate,
            LocalDate endDate,
            CourseStaffAssignmentStatus status
    ) {
        if (!ParticipationRoleConflictPolicy.reservesStaffRole(status)) {
            return;
        }
        Set<UUID> distinctCourseIds = normalizeDistinctIds(courseIds);
        if (personId == null || distinctCourseIds.isEmpty() || startDate == null) {
            return;
        }
        requireCompatibleTransaction();
        UUID tenantId = TenantContext.requireTenantId();
        if (conflictQueryRepository.existsConflictingStudentEnrollment(
                tenantId, personId, distinctCourseIds, startDate, endDate)) {
            ParticipationRoleConflictPolicy.throwConflict();
        }
    }

    private static void requireCompatibleTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "CourseParticipationRoleGuard requires an active transaction");
        }
        Integer isolationLevel = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (isolationLevel != null
                && (isolationLevel == Connection.TRANSACTION_REPEATABLE_READ
                || isolationLevel == Connection.TRANSACTION_SERIALIZABLE)) {
            throw new IllegalStateException(
                    "CourseParticipationRoleGuard requires READ COMMITTED isolation; snapshot isolation ("
                            + isolationLevel + ") can hide newly committed cross-role writes");
        }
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
