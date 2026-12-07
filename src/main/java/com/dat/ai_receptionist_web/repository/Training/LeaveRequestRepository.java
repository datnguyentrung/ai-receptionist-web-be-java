package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.Collection;
import java.util.UUID;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID> {
    @Query(
            value = "select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession cs join fetch cs.course left join fetch lr.makeupClassSession mcs left join fetch mcs.course left join fetch lr.studentEnrollment join fetch lr.createdByUser left join fetch lr.reviewedByUser where (:status is null or lr.status = :status)",
            countQuery = "select count(lr) from LeaveRequest lr where (:status is null or lr.status = :status)"
    )
    Page<LeaveRequest> findAllDetailedByStatus(@Param("status") LeaveRequestStatus status, Pageable pageable);
    long countByStatus(LeaveRequestStatus status);
    @Query("select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession left join fetch lr.makeupClassSession left join fetch lr.studentEnrollment join fetch lr.createdByUser left join fetch lr.reviewedByUser")
    Page<LeaveRequest> findAllDetailed(Pageable pageable);
    @Query("select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession left join fetch lr.makeupClassSession left join fetch lr.studentEnrollment se left join fetch se.coursePurchase cp left join fetch cp.trainingPlan tp left join fetch tp.course join fetch lr.createdByUser left join fetch lr.reviewedByUser where lr.leaveRequestId=:id")
    Optional<LeaveRequest> findDetailedById(@Param("id") UUID id);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select lr from LeaveRequest lr left join fetch lr.makeupClassSession left join fetch lr.studentEnrollment where lr.leaveRequestId=:id")
    Optional<LeaveRequest> findByIdForUpdate(@Param("id") UUID id);
    boolean existsByPerson_PersonIdAndClassSession_ClassSessionIdAndPurposeAndStatusIn(
            UUID personId, UUID classSessionId, LeaveRequestPurpose purpose, Collection<LeaveRequestStatus> statuses);
    boolean existsByPerson_PersonIdAndMakeupClassSession_ClassSessionIdAndStatusIn(
            UUID personId, UUID makeupClassSessionId, Collection<LeaveRequestStatus> statuses);
    @Query("select lr from LeaveRequest lr where lr.classSession.classSessionId in :sessionIds")
    java.util.List<LeaveRequest> findByClassSessionIds(@Param("sessionIds") Collection<UUID> sessionIds);
}
