package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface StudentSessionBookingRepository extends JpaRepository<StudentSessionBooking, UUID> {
    @Query("select b from StudentSessionBooking b join fetch b.enrollment e join fetch b.classSession s join fetch s.course left join fetch b.leaveRequest where e.studentPerson.personId = :personId and s.sessionDate between :fromDate and :toDate")
    List<StudentSessionBooking> findTimetable(@Param("personId") UUID personId, @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);
    @Query("select count(b) from StudentSessionBooking b join b.classSession s left join b.leaveRequest r left join r.classSession sourceSession left join sourceSession.courseSchedule sourceSchedule where s.courseSchedule.courseScheduleId = :id or sourceSchedule.courseScheduleId = :id")
    long countByClassSession_CourseSchedule_CourseScheduleId(@Param("id") UUID id);

    @Query(value = """
        select exists(
            select 1 from training.student_session_booking ssb
            join training.class_session cs on cs.class_session_id = ssb.class_session_id
            left join training.leave_request lr on lr.leave_request_id = ssb.leave_request_id
            left join training.class_session cs2 on cs2.class_session_id = lr.class_session_id
            where cs.course_schedule_id = :id or cs2.course_schedule_id = :id
        )
        """, nativeQuery = true)
    boolean existsForCourseSchedule(@Param("id") UUID id);

    @Query("""
        select b from StudentSessionBooking b join fetch b.enrollment e
        join fetch e.coursePurchase p join fetch p.trainingPlan
        join fetch b.classSession s
        left join b.leaveRequest r
        left join r.classSession sourceSession
        left join sourceSession.courseSchedule sourceSchedule
        where (s.courseSchedule.courseScheduleId = :id and s.sessionDate >= :fromDate)
           or (sourceSchedule.courseScheduleId = :id and sourceSession.sessionDate >= :fromDate)
        """)
    List<StudentSessionBooking> findForTypeChange(@Param("id") UUID id, @Param("fromDate") LocalDate fromDate);

    @Query("""
        select b from StudentSessionBooking b join fetch b.enrollment e join fetch b.classSession s
        left join fetch b.leaveRequest leaveRequest left join fetch leaveRequest.classSession
        where e.studentEnrollmentId in :ids and s.sessionDate >= :fromDate
        """)
    List<StudentSessionBooking> findForTypeChangeValidation(@Param("ids") Collection<UUID> ids,
                                                          @Param("fromDate") LocalDate fromDate);
    interface SessionBookingCount { UUID getSessionId(); long getBookingCount(); }
    @Query("select b.classSession.classSessionId as sessionId, count(b) as bookingCount from StudentSessionBooking b where b.classSession.classSessionId in :ids and b.status <> com.dat.ai_receptionist_web.enums.Training.BookingStatus.CANCELLED group by b.classSession.classSessionId")
    List<SessionBookingCount> countBySessionIds(@Param("ids") Collection<UUID> ids);

    boolean existsByClassSession_ClassSessionId(UUID classSessionId);

    long countByClassSession_ClassSessionIdAndStatusNot(UUID classSessionId, BookingStatus status);
    @Query("""
        select count(distinct e.studentEnrollmentId) from StudentEnrollmentSchedule link
        join link.studentEnrollment e, ClassSession session
        where session.classSessionId = :sessionId and link.courseSchedule = session.courseSchedule
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and session.sessionDate between e.startDate and e.endDate
          and (link.effectiveFrom is null or link.effectiveFrom <= session.sessionDate)
          and (link.effectiveTo is null or link.effectiveTo >= session.sessionDate)
          and (link.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE or link.effectiveTo is not null)
          and not exists (select 1 from StudentSessionBooking b where b.enrollment = e and b.classSession = session)
          and not exists (select 1 from LeaveRequest lr where lr.person = e.studentPerson and lr.classSession = session
              and lr.status = com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus.APPROVED)
        """)
    long countUnmaterializedRecurringParticipants(@Param("sessionId") UUID sessionId);
    Optional<StudentSessionBooking> findByStudentSessionBookingIdAndEnrollment_StudentEnrollmentId(UUID bookingId, UUID enrollmentId);
    boolean existsByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(UUID enrollmentId, UUID classSessionId);
    List<StudentSessionBooking> findByClassSession_ClassSessionIdAndStatus(UUID classSessionId, BookingStatus status);

    @Query("""
        select b.enrollment.studentEnrollmentId as enrollmentId,
               b.classSession.classSessionId as classSessionId
        from StudentSessionBooking b
        where b.classSession.classSessionId in :classSessionIds
    """)
    List<EnrollmentSessionPair> findEnrollmentSessionPairsByClassSessionIds(
            @Param("classSessionIds") Collection<UUID> classSessionIds);

    interface EnrollmentSessionPair {
        UUID getEnrollmentId();
        UUID getClassSessionId();
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from StudentSessionBooking b join fetch b.enrollment e join fetch e.coursePurchase p where b.studentSessionBookingId = :id")
    Optional<StudentSessionBooking> findDetailedByIdForUpdate(@Param("id") UUID id);

    Optional<StudentSessionBooking> findByLeaveRequest_LeaveRequestId(UUID leaveRequestId);

    Optional<StudentSessionBooking> findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
            UUID enrollmentId, UUID classSessionId);

    @Query("""
        select b from StudentSessionBooking b
        join fetch b.enrollment e
        join fetch e.coursePurchase p
        join fetch p.trainingPlan tp
        join fetch tp.course
        join fetch b.classSession session
        where e.studentPerson.personId = :personId
          and b.classSession.classSessionId = :classSessionId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
        """)
    List<StudentSessionBooking> findReservedByPersonAndClassSession(
            @Param("personId") UUID personId,
            @Param("classSessionId") UUID classSessionId);

    @Query("""
        select b from StudentSessionBooking b
        join fetch b.classSession session
        join fetch session.course
        where b.enrollment.studentPerson.personId = :personId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
        """)
    List<StudentSessionBooking> findReservedByPersonId(@Param("personId") UUID personId);

    @Query("""
        select b from StudentSessionBooking b
        join fetch b.classSession session
        join fetch session.course
        where b.enrollment.studentEnrollmentId = :enrollmentId
        order by session.sessionDate, session.startTime
    """)
    List<StudentSessionBooking> findDetailedByEnrollmentId(@Param("enrollmentId") UUID enrollmentId);

    @Query("""
        select count(b) from StudentSessionBooking b
        where b.enrollment.studentEnrollmentId = :enrollmentId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
          and b.source <> com.dat.ai_receptionist_web.enums.Training.BookingSource.MAKEUP
          and b.classSession.sessionDate between :weekStart and :weekEnd
    """)
    long countNormalReservedInWeek(@Param("enrollmentId") UUID enrollmentId,
                                   @Param("weekStart") LocalDate weekStart,
                                   @Param("weekEnd") LocalDate weekEnd);

    @Query("""
        select count(b) from StudentSessionBooking b
        where b.enrollment.studentEnrollmentId = :enrollmentId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
          and b.source <> com.dat.ai_receptionist_web.enums.Training.BookingSource.MAKEUP
    """)
    long countNormalReserved(@Param("enrollmentId") UUID enrollmentId);

    @Query("""
        select count(b) from StudentSessionBooking b
        where b.enrollment.studentEnrollmentId = :enrollmentId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.SETTLED
          and b.source <> com.dat.ai_receptionist_web.enums.Training.BookingSource.MAKEUP
    """)
    long countNormalSettled(@Param("enrollmentId") UUID enrollmentId);

    @Query("""
        select (count(b) > 0) from StudentSessionBooking b
        where b.enrollment.studentEnrollmentId = :enrollmentId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
          and b.classSession.sessionDate = :sessionDate
          and b.classSession.startTime < :endTime
          and b.classSession.endTime > :startTime
    """)
    boolean existsReservedTimeConflict(@Param("enrollmentId") UUID enrollmentId,
                                       @Param("sessionDate") LocalDate sessionDate,
                                       @Param("startTime") java.time.LocalTime startTime,
                                       @Param("endTime") java.time.LocalTime endTime);

    @Query("""
        select distinct b.enrollment.studentPerson.personId
        from StudentSessionBooking b
        where b.classSession.classSessionId = :classSessionId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
    """)
    Set<UUID> findReservedPersonIdsBySessionId(@Param("classSessionId") UUID classSessionId);

    @Query("""
        select b.enrollment.studentPerson.personId as personId,
               count(distinct b.classSession.classSessionId) as sessionCount
        from StudentSessionBooking b
        where b.classSession.classSessionId in :sessionIds
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
        group by b.enrollment.studentPerson.personId
        """)
    List<ReservedSessionCount> countReservedSessionsByPerson(@Param("sessionIds") Collection<UUID> sessionIds);

    interface ReservedSessionCount {
        UUID getPersonId();
        long getSessionCount();
    }

    @Query("""
        select b
        from StudentSessionBooking b
        join fetch b.enrollment e
        join fetch e.studentPerson p
        where b.classSession.classSessionId = :classSessionId
          and b.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED
          and b.source = com.dat.ai_receptionist_web.enums.Training.BookingSource.MAKEUP
    """)
    List<StudentSessionBooking> findReservedMakeupBookingsBySessionId(@Param("classSessionId") UUID classSessionId);
}
