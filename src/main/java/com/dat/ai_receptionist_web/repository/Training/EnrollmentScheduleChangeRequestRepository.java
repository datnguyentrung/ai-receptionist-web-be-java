package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.EnrollmentScheduleChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface EnrollmentScheduleChangeRequestRepository extends JpaRepository<EnrollmentScheduleChangeRequest, UUID> {
    @Query("select r.currentSchedule.studentEnrollment.studentPerson.personId from EnrollmentScheduleChangeRequest r where r.enrollmentScheduleChangeRequestId = :id")
    Optional<UUID> findStudentPersonIdById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from EnrollmentScheduleChangeRequest r join fetch r.currentSchedule s join fetch s.studentEnrollment join fetch r.targetCourseSchedule where r.enrollmentScheduleChangeRequestId = :id")
    Optional<EnrollmentScheduleChangeRequest> findDetailedByIdForUpdate(@Param("id") UUID id);

    @Query("select r from EnrollmentScheduleChangeRequest r join fetch r.currentSchedule s join fetch s.studentEnrollment se join fetch se.studentPerson where r.tenantId = :tenantId and r.status = :status and r.effectiveFrom = :effectiveFrom")
    java.util.List<EnrollmentScheduleChangeRequest> findByStatusAndEffectiveFrom(
            @Param("tenantId") UUID tenantId,
            @Param("status") com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleChangeRequestStatus status,
            @Param("effectiveFrom") java.time.LocalDate effectiveFrom);
}
