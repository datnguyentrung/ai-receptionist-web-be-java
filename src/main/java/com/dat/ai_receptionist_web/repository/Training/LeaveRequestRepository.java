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

    @Query(
            value = """
                    select lr from LeaveRequest lr
                    join fetch lr.person
                    join fetch lr.classSession cs
                    join fetch cs.course
                    left join fetch lr.makeupClassSession mcs
                    left join fetch mcs.course
                    left join fetch lr.studentEnrollment
                    join fetch lr.createdByUser
                    left join fetch lr.reviewedByUser
                    where (:status is null or lr.status = :status)
                      and (
                        (:activePersonId is not null and lr.person.personId = :activePersonId)
                        or (:includeDependents = true and :userId is not null and exists (
                            select 1 from UserPerson up
                            where up.user.userId = :userId
                              and up.person.personId = lr.person.personId
                              and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                              and up.active = true
                        ))
                        or (:activePersonId is not null and exists (
                            select 1 from CourseStaffAssignment csa
                            where csa.staffPerson.personId = :activePersonId
                              and csa.courseSchedule.course.courseId = cs.course.courseId
                              and csa.startDate <= cs.sessionDate
                              and (csa.endDate is null or csa.endDate >= cs.sessionDate)
                              and csa.assignmentStatus in (
                                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                              )
                        ))
                      )
                    """,
            countQuery = """
                    select count(lr) from LeaveRequest lr
                    join lr.classSession cs
                    where (:status is null or lr.status = :status)
                      and (
                        (:activePersonId is not null and lr.person.personId = :activePersonId)
                        or (:includeDependents = true and :userId is not null and exists (
                            select 1 from UserPerson up
                            where up.user.userId = :userId
                              and up.person.personId = lr.person.personId
                              and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                              and up.active = true
                        ))
                        or (:activePersonId is not null and exists (
                            select 1 from CourseStaffAssignment csa
                            where csa.staffPerson.personId = :activePersonId
                              and csa.courseSchedule.course.courseId = cs.course.courseId
                              and csa.startDate <= cs.sessionDate
                              and (csa.endDate is null or csa.endDate >= cs.sessionDate)
                              and csa.assignmentStatus in (
                                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                              )
                        ))
                      )
                    """
    )
    Page<LeaveRequest> findAllDetailedByStatusAndScope(
            @Param("status") LeaveRequestStatus status,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("includeDependents") boolean includeDependents,
            Pageable pageable);

    long countByStatus(LeaveRequestStatus status);

    @Query("""
            select count(lr) from LeaveRequest lr
            join lr.classSession cs
            where lr.status = :status
              and (
                (:activePersonId is not null and lr.person.personId = :activePersonId)
                or (:includeDependents = true and :userId is not null and exists (
                    select 1 from UserPerson up
                    where up.user.userId = :userId
                      and up.person.personId = lr.person.personId
                      and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                      and up.active = true
                ))
                or (:activePersonId is not null and exists (
                    select 1 from CourseStaffAssignment csa
                    where csa.staffPerson.personId = :activePersonId
                      and csa.courseSchedule.course.courseId = cs.course.courseId
                      and csa.startDate <= cs.sessionDate
                      and (csa.endDate is null or csa.endDate >= cs.sessionDate)
                      and csa.assignmentStatus in (
                          com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                          com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                      )
                ))
              )
            """)
    long countByStatusAndScope(
            @Param("status") LeaveRequestStatus status,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("includeDependents") boolean includeDependents);

    @Query(value = "select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession left join fetch lr.makeupClassSession left join fetch lr.studentEnrollment join fetch lr.createdByUser left join fetch lr.reviewedByUser", countQuery = "select count(lr) from LeaveRequest lr")
    Page<LeaveRequest> findAllDetailed(Pageable pageable);
    @Query("select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession left join fetch lr.makeupClassSession left join fetch lr.studentEnrollment se left join fetch se.coursePurchase cp left join fetch cp.trainingPlan tp left join fetch tp.course join fetch lr.createdByUser left join fetch lr.reviewedByUser where lr.leaveRequestId=:id")
    Optional<LeaveRequest> findDetailedById(@Param("id") UUID id);

    @Query("""
            select lr from LeaveRequest lr
            join fetch lr.person
            join fetch lr.classSession cs
            join fetch cs.course
            left join fetch lr.makeupClassSession
            left join fetch lr.studentEnrollment se
            left join fetch se.coursePurchase cp
            left join fetch cp.trainingPlan tp
            left join fetch tp.course
            join fetch lr.createdByUser
            left join fetch lr.reviewedByUser
            where lr.leaveRequestId = :id
              and (
                (:activePersonId is not null and lr.person.personId = :activePersonId)
                or (:includeDependents = true and :userId is not null and exists (
                    select 1 from UserPerson up
                    where up.user.userId = :userId
                      and up.person.personId = lr.person.personId
                      and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                      and up.active = true
                ))
                or (:activePersonId is not null and exists (
                    select 1 from CourseStaffAssignment csa
                    where csa.staffPerson.personId = :activePersonId
                      and csa.courseSchedule.course.courseId = cs.course.courseId
                      and csa.startDate <= cs.sessionDate
                      and (csa.endDate is null or csa.endDate >= cs.sessionDate)
                      and csa.assignmentStatus in (
                          com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                          com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                      )
                ))
              )
            """)
    Optional<LeaveRequest> findAccessibleDetailedById(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("includeDependents") boolean includeDependents);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select lr from LeaveRequest lr where lr.leaveRequestId=:id")
    Optional<LeaveRequest> findByIdForUpdate(@Param("id") UUID id);
    @Query("select lr.leaveRequestId from LeaveRequest lr where lr.status = com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus.APPROVED and lr.classSession.sessionDate between :fromDate and :toDate order by lr.classSession.sessionDate, lr.leaveRequestId")
    java.util.List<UUID> findApprovedForReconciliation(@Param("fromDate") java.time.LocalDate fromDate,
            @Param("toDate") java.time.LocalDate toDate, Pageable pageable);
    @Query("select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession s join fetch s.course left join fetch lr.makeupClassSession m left join fetch m.course where lr.person.personId = :personId and lr.status = com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus.APPROVED and (s.sessionDate between :fromDate and :toDate or m.sessionDate between :fromDate and :toDate)")
    java.util.List<LeaveRequest> findApprovedTimetable(@Param("personId") UUID personId,
            @Param("fromDate") java.time.LocalDate fromDate, @Param("toDate") java.time.LocalDate toDate);
    boolean existsByClassSession_ClassSessionIdOrMakeupClassSession_ClassSessionId(
            UUID classSessionId, UUID makeupClassSessionId);

    boolean existsByPerson_PersonIdAndClassSession_ClassSessionIdAndPurposeAndStatusIn(
            UUID personId, UUID classSessionId, LeaveRequestPurpose purpose, Collection<LeaveRequestStatus> statuses);
    boolean existsByPerson_PersonIdAndMakeupClassSession_ClassSessionIdAndStatusIn(
            UUID personId, UUID makeupClassSessionId, Collection<LeaveRequestStatus> statuses);
    @Query("select lr from LeaveRequest lr left join fetch lr.person where lr.classSession.classSessionId in :sessionIds")
    java.util.List<LeaveRequest> findByClassSessionIds(@Param("sessionIds") Collection<UUID> sessionIds);

    @Query("select lr from LeaveRequest lr join fetch lr.person join fetch lr.classSession join fetch lr.makeupClassSession mcs join fetch mcs.course where lr.makeupClassSession.classSessionId = :sessionId and lr.status = :status")
    java.util.List<LeaveRequest> findByMakeupSessionIdAndStatus(@Param("sessionId") UUID sessionId, @Param("status") LeaveRequestStatus status);
}
