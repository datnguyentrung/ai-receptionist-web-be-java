package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.ParticipationRoleConflictQueryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseParticipationRoleGuardTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID PERSON_LOW = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID PERSON_HIGH = UUID.fromString("80000000-0000-4000-8000-000000000001");
    private static final UUID COURSE_1 = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID COURSE_2 = UUID.fromString("20000000-0000-4000-8000-000000000002");

    @Mock
    private PersonRepository personRepository;

    @Mock
    private ParticipationRoleConflictQueryRepository conflictQueryRepository;

    private CourseParticipationRoleGuard guard;

    @BeforeEach
    void setUp() {
        guard = new CourseParticipationRoleGuard(personRepository, conflictQueryRepository);
        TenantContext.setTenantId(TENANT_ID);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(Connection.TRANSACTION_READ_COMMITTED);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(null);
        TenantContext.clear();
    }

    @Test
    void lockPersonsLocksDistinctNonNullIdsInCanonicalAscendingOrder() {
        guard.lockPersons(Arrays.asList(PERSON_HIGH, null, PERSON_LOW, PERSON_HIGH));

        InOrder order = inOrder(personRepository);
        order.verify(personRepository).lockForParticipation(PERSON_LOW);
        order.verify(personRepository).lockForParticipation(PERSON_HIGH);
        order.verifyNoMoreInteractions();
        verifyNoInteractions(conflictQueryRepository);
    }

    @Test
    void rejectsCallOutsideActiveTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);

        assertThatThrownBy(() -> guard.lockPerson(PERSON_LOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("active transaction");
        verifyNoInteractions(personRepository, conflictQueryRepository);
    }

    @Test
    void rejectsSnapshotIsolationLevels() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(Connection.TRANSACTION_REPEATABLE_READ);
        assertThatThrownBy(() -> guard.lockPerson(PERSON_LOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("READ COMMITTED");

        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(Connection.TRANSACTION_SERIALIZABLE);
        assertThatThrownBy(() -> guard.checkNoStaffConflictForStudent(
                PERSON_LOW, List.of(COURSE_1), LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30),
                StudentEnrollmentStatus.ACTIVE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("READ COMMITTED");

        verifyNoInteractions(personRepository, conflictQueryRepository);
    }

    @Test
    void allowsDefaultIsolationLevel() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(null);
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);
        when(conflictQueryRepository.existsConflictingStaffAssignment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_1), start, end)).thenReturn(false);

        guard.assertNoStaffConflictForStudent(
                PERSON_LOW, List.of(COURSE_1), start, end, StudentEnrollmentStatus.ACTIVE);

        verify(personRepository).lockForParticipation(PERSON_LOW);
        verify(conflictQueryRepository).existsConflictingStaffAssignment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_1), start, end);
    }

    @Test
    void assertNoStaffConflictForStudentLocksThenThrows409OnConflict() {
        LocalDate start = LocalDate.of(2026, 5, 1);
        LocalDate end = LocalDate.of(2026, 5, 31);
        when(conflictQueryRepository.existsConflictingStaffAssignment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_1, COURSE_2), start, end)).thenReturn(true);

        assertThatThrownBy(() -> guard.assertNoStaffConflictForStudent(
                PERSON_LOW, List.of(COURSE_1, COURSE_2, COURSE_1), start, end, StudentEnrollmentStatus.PENDING_START))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getErrorCode())
                        .isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        InOrder order = inOrder(personRepository, conflictQueryRepository);
        order.verify(personRepository).lockForParticipation(PERSON_LOW);
        order.verify(conflictQueryRepository).existsConflictingStaffAssignment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_1, COURSE_2), start, end);
    }

    @Test
    void assertNoStaffConflictForStudentSkipsCancelledOrEmptyCourses() {
        LocalDate start = LocalDate.of(2026, 5, 1);
        LocalDate end = LocalDate.of(2026, 5, 31);

        guard.assertNoStaffConflictForStudent(
                PERSON_LOW, List.of(COURSE_1), start, end, StudentEnrollmentStatus.CANCELLED);
        guard.assertNoStaffConflictForStudent(
                PERSON_LOW, List.of(), start, end, StudentEnrollmentStatus.ACTIVE);

        verifyNoInteractions(personRepository, conflictQueryRepository);
    }

    @Test
    void assertNoStudentConflictForStaffSupportsUnboundedEndAndThrows409OnConflict() {
        LocalDate start = LocalDate.of(2026, 6, 1);
        when(conflictQueryRepository.existsConflictingStudentEnrollment(
                TENANT_ID, PERSON_HIGH, Set.of(COURSE_1), start, null)).thenReturn(true);

        assertThatThrownBy(() -> guard.assertNoStudentConflictForStaff(
                PERSON_HIGH, List.of(COURSE_1), start, null, CourseStaffAssignmentStatus.ACTIVE))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getErrorCode())
                        .isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        InOrder order = inOrder(personRepository, conflictQueryRepository);
        order.verify(personRepository).lockForParticipation(PERSON_HIGH);
        order.verify(conflictQueryRepository).existsConflictingStudentEnrollment(
                TENANT_ID, PERSON_HIGH, Set.of(COURSE_1), start, null);
    }

    @Test
    void assertNoStudentConflictForStaffSkipsCancelledOrEmptyCourses() {
        LocalDate start = LocalDate.of(2026, 6, 1);

        guard.assertNoStudentConflictForStaff(
                PERSON_HIGH, List.of(COURSE_1), start, null, CourseStaffAssignmentStatus.CANCELLED);
        guard.assertNoStudentConflictForStaff(
                PERSON_HIGH, List.of(), start, null, CourseStaffAssignmentStatus.SUSPENDED);

        verifyNoInteractions(personRepository, conflictQueryRepository);
    }

    @Test
    void checkMethodsDoNotReLockWhenCallerAlreadyLocked() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        LocalDate end = LocalDate.of(2026, 7, 31);
        when(conflictQueryRepository.existsConflictingStudentEnrollment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_2), start, end)).thenReturn(false);

        guard.checkNoStudentConflictForStaff(
                PERSON_LOW, List.of(COURSE_2), start, end, CourseStaffAssignmentStatus.ENDED);

        verify(personRepository, never()).lockForParticipation(any());
        verify(conflictQueryRepository).existsConflictingStudentEnrollment(
                TENANT_ID, PERSON_LOW, Set.of(COURSE_2), start, end);
    }
}
