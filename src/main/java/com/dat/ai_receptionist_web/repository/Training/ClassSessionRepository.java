package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClassSessionRepository extends JpaRepository<ClassSession, UUID> {
    @Query("""
        select distinct c from ClassSession c join fetch c.course left join fetch c.branch
        where c.sessionDate between :fromDate and :toDate and exists (
            select 1 from StudentEnrollmentSchedule link join link.studentEnrollment e
            where e.studentPerson.personId = :personId
              and e.status in (com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE,
                  com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.COMPLETED,
                  com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.EXPIRED)
              and c.sessionDate between e.startDate and e.endDate
              and link.courseSchedule = c.courseSchedule
              and (link.effectiveFrom is null or link.effectiveFrom <= c.sessionDate)
              and (link.effectiveTo is null or link.effectiveTo >= c.sessionDate)
              and (link.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE or link.effectiveTo is not null)
        )
        """)
    List<ClassSession> findPersonalTimetableSessions(@Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate, @Param("personId") UUID personId);

    @Query("""
        select (count(link) > 0) from StudentEnrollmentSchedule link
        join link.studentEnrollment e join link.courseSchedule cs
        where e.studentPerson.personId = :personId
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and :date between e.startDate and e.endDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :date)
          and (link.effectiveTo is null or link.effectiveTo >= :date)
          and (link.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE or link.effectiveTo is not null)
          and (cs.startDate is null or cs.startDate <= :date) and (cs.endDate is null or cs.endDate >= :date)
          and cs.weekday = :weekday and cs.startTime < :endTime and cs.endTime > :startTime
          and cs.courseScheduleId <> :excludedScheduleId
        """)
    boolean existsPersonalScheduleOverlap(@Param("personId") UUID personId, @Param("date") LocalDate date,
            @Param("weekday") com.dat.ai_receptionist_web.enums.Core.Weekday weekday,
            @Param("startTime") LocalTime startTime, @Param("endTime") LocalTime endTime,
            @Param("excludedScheduleId") UUID excludedScheduleId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ClassSession s where s.courseSchedule.courseScheduleId = :id and s.sessionDate >= :fromDate order by s.sessionDate, s.classSessionId")
    List<ClassSession> findForTypeChange(@Param("id") UUID id, @Param("fromDate") LocalDate fromDate);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ClassSession c join fetch c.course join fetch c.courseSchedule where c.classSessionId = :id")
    Optional<ClassSession> findDetailedByIdForUpdate(@Param("id") UUID id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ClassSession c where c.classSessionId in :ids order by c.classSessionId")
    List<ClassSession> lockParticipationSessions(@Param("ids") Collection<UUID> ids);

    @Query("select c from ClassSession c join fetch c.course join fetch c.courseSchedule where c.classSessionId = :id")
    Optional<ClassSession> findDetailedById(@Param("id") UUID id);

    boolean existsByCourseSchedule_CourseScheduleId(UUID courseScheduleId);
    @Modifying
    @Query(value = """
        update training.class_session
           set schedule_level = :level
         where course_id = :courseId
           and session_date >= :fromDate
           and status in ('SCHEDULED', 'POSTPONED')
    """, nativeQuery = true)
    int updateFutureScheduleLevel(
            @Param("courseId") UUID courseId,
            @Param("fromDate") LocalDate fromDate,
            @Param("level") String level
    );

    @Modifying
    @Query(value = """
        update training.class_session
           set course_schedule_id = :scheduleId,
               schedule_session_type = :sessionType
         where class_session_id in (:ids)
    """, nativeQuery = true)
    int bulkUpdateTypeChange(
            @Param("ids") Collection<UUID> ids,
            @Param("scheduleId") UUID scheduleId,
            @Param("sessionType") String sessionType
    );

    @Query("""
        select coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED then 1 else 0 end), 0) as scheduled,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE then 1 else 0 end), 0) as active,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.COMPLETED then 1 else 0 end), 0) as completed,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.TERMINATED then 1 else 0 end), 0) as terminated,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.CANCELLED then 1 else 0 end), 0) as cancelled,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.POSTPONED then 1 else 0 end), 0) as postponed,
               count(c) as total
        from CourseSchedule schedule
        left join ClassSession c on c.courseSchedule.courseScheduleId = schedule.courseScheduleId
            and c.sessionDate >= schedule.startDate
            and (schedule.endDate is null or c.sessionDate <= schedule.endDate)
        where schedule.courseScheduleId = :courseScheduleId
    """)
    LearningProgressRow findLearningProgressByCourseScheduleId(@Param("courseScheduleId") UUID courseScheduleId);

    interface LearningProgressRow {
        long getScheduled();

        long getActive();

        long getCompleted();

        long getTerminated();

        long getCancelled();

        long getPostponed();

        long getTotal();
    }

    @Query("""
        select schedule.courseScheduleId as courseScheduleId,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED then 1 else 0 end), 0) as scheduled,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE then 1 else 0 end), 0) as active,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.COMPLETED then 1 else 0 end), 0) as completed,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.TERMINATED then 1 else 0 end), 0) as terminated,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.CANCELLED then 1 else 0 end), 0) as cancelled,
               coalesce(sum(case when c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.POSTPONED then 1 else 0 end), 0) as postponed,
               count(c) as total
        from CourseSchedule schedule
        left join ClassSession c on c.courseSchedule.courseScheduleId = schedule.courseScheduleId
            and c.sessionDate >= schedule.startDate
            and (schedule.endDate is null or c.sessionDate <= schedule.endDate)
        where schedule.courseScheduleId in :courseScheduleIds
        group by schedule.courseScheduleId
    """)
    List<CourseScheduleLearningProgressRow> findLearningProgressByCourseScheduleIds(
            @Param("courseScheduleIds") Collection<UUID> courseScheduleIds
    );

    interface CourseScheduleLearningProgressRow extends LearningProgressRow {
        UUID getCourseScheduleId();
    }

    @Modifying
    @Query("""
        update ClassSession c
           set c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE
         where c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED
           and c.sessionDate = :sessionDate
           and c.startTime <= :thresholdTime
    """)
    int activateScheduledSessions(
            @Param("sessionDate") LocalDate sessionDate,
            @Param("thresholdTime") LocalTime thresholdTime
    );

    @Query("""
        select c
        from ClassSession c
        where c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE
          and c.attendanceClosed = true
          and (
              c.sessionDate < :thresholdDate
              or (c.sessionDate = :thresholdDate and c.endTime <= :thresholdTime)
          )
    """)
    List<ClassSession> findSessionsToComplete(
            @Param("thresholdDate") LocalDate thresholdDate,
            @Param("thresholdTime") LocalTime thresholdTime
    );

    @Modifying
    @Query("""
        update ClassSession c
           set c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.COMPLETED
         where c.classSessionId = :classSessionId
           and c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE
    """)
    int markSessionCompleted(@Param("classSessionId") UUID classSessionId);

    @Query("""
        select c
        from ClassSession c
        where c.status = com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE
          and c.attendanceClosed = false
          and c.sessionDate <= :sessionDate
          and (c.attendanceReopenedUntil is null or c.attendanceReopenedUntil <= current_timestamp)
    """)
    List<ClassSession> findSessionsToClose(@Param("sessionDate") LocalDate sessionDate);

    @Query("""
        select c
        from ClassSession c
        where c.course.courseId = :courseId
          and c.sessionDate >= :fromDate
          and c.status in (
              com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED,
              com.dat.ai_receptionist_web.enums.Training.SessionStatus.POSTPONED
          )
          and (c.sessionDate > :today or c.endTime > :nowTime)
    """)
    List<ClassSession> findUpcomingSessionsToCancel(
            @Param("courseId") UUID courseId,
            @Param("fromDate") LocalDate fromDate,
            @Param("today") LocalDate today,
            @Param("nowTime") LocalTime nowTime
    );

    @Query("""
        select c.sessionDate
        from ClassSession c
        where c.course.courseId = :courseId
          and c.sessionDate between :fromDate and :untilDate
          and c.status <> :excluded
    """)
    List<LocalDate> findSessionDatesByCourseAndRange(
            @Param("courseId") UUID courseId,
            @Param("fromDate") LocalDate fromDate,
            @Param("untilDate") LocalDate untilDate,
            @Param("excluded") SessionStatus excluded
    );

    boolean existsByCourse_CourseIdAndSessionDateAndStatusNot(
            UUID courseId, LocalDate sessionDate, SessionStatus status);

    List<ClassSession> findByCourse_CourseIdAndSessionDateBetweenAndStatusNot(
            UUID courseId, LocalDate fromDate, LocalDate untilDate, SessionStatus status);

    @Query("""
        select c
        from ClassSession c
        join fetch c.course course
        left join fetch c.branch
        where c.sessionDate >= :fromDate
          and c.sessionDate <= :toDate
          and (
              :unrestricted = true
              or exists (
                  select 1
                  from CourseStaffAssignment a
                  where a.staffPerson.personId = :activePersonId
                    and a.courseSchedule.courseScheduleId = c.courseSchedule.courseScheduleId
                    and a.startDate <= c.sessionDate
                    and (a.endDate is null or a.endDate >= c.sessionDate)
                    and a.assignmentStatus in (
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                    )
              )
              or exists (
                  select 1
                  from StudentEnrollment enrollment
                  join enrollment.studentPerson student
                  join StudentEnrollmentSchedule enrollmentSchedule
                    on enrollmentSchedule.studentEnrollment.studentEnrollmentId = enrollment.studentEnrollmentId
                  where student.personId = :activePersonId
                    and enrollment.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
                    and enrollmentSchedule.courseSchedule.courseScheduleId = c.courseSchedule.courseScheduleId
                    and enrollmentSchedule.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                    and (enrollmentSchedule.effectiveFrom is null or enrollmentSchedule.effectiveFrom <= c.sessionDate)
                    and (enrollmentSchedule.effectiveTo is null or enrollmentSchedule.effectiveTo >= c.sessionDate)
              )
          )
        order by c.sessionDate asc, c.startTime asc
    """)
    List<ClassSession> findCalendarSessions(
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted
    );

    @Query("""
        select c
        from ClassSession c
        left join fetch c.course
        left join fetch c.branch
        left join fetch c.courseSchedule courseSchedule
        left join fetch courseSchedule.branch
        where :unrestricted = true
           or exists (
               select 1
               from CourseStaffAssignment a
               where a.staffPerson.personId = :activePersonId
                 and a.courseSchedule.courseScheduleId = c.courseSchedule.courseScheduleId
                 and a.startDate <= c.sessionDate
                 and (a.endDate is null or a.endDate >= c.sessionDate)
                 and a.assignmentStatus in (
                     com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                     com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                 )
           )
    """)
    Page<ClassSession> findAccessible(
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            Pageable pageable
    );

    @Query("""
        select c
        from ClassSession c
        left join fetch c.course
        left join fetch c.branch
        left join fetch c.courseSchedule courseSchedule
        left join fetch courseSchedule.branch
        where c.classSessionId = :id
          and (
              :unrestricted = true
              or exists (
                  select 1
                  from CourseStaffAssignment a
                  where a.staffPerson.personId = :activePersonId
                    and a.courseSchedule.courseScheduleId = c.courseSchedule.courseScheduleId
                    and a.startDate <= c.sessionDate
                    and (a.endDate is null or a.endDate >= c.sessionDate)
                    and a.assignmentStatus in (
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                    )
              )
          )
    """)
    Optional<ClassSession> findAccessibleById(
            @Param("id") UUID id,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted
    );

    @Query("""
        select c from ClassSession c
        join fetch c.course
        join fetch c.branch
        join fetch c.courseSchedule schedule
        join fetch schedule.branch
        where c.sessionDate between :fromDate and :toDate
          and c.status in (com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED,
                           com.dat.ai_receptionist_web.enums.Training.SessionStatus.ACTIVE)
        order by c.sessionDate, c.startTime
    """)
    List<ClassSession> findFutureBookableCandidates(@Param("fromDate") LocalDate fromDate,
                                                     @Param("toDate") LocalDate toDate);

    @Query("""
        select c
        from ClassSession c
        join fetch c.course
        left join fetch c.courseSchedule
        where c.tenantId = :tenantId
          and c.sessionDate between :fromDate and :toDate
          and c.status in :statuses
        order by c.sessionDate asc, c.startTime asc
    """)
    List<ClassSession> findSessionsBetweenDatesAndStatuses(
            @Param("tenantId") UUID tenantId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("statuses") List<com.dat.ai_receptionist_web.enums.Training.SessionStatus> statuses
    );

    @Query("""
        select (count(c) > 0) from ClassSession c
        where c.branch.branchId = :branchId
          and c.sessionDate = :sessionDate
          and c.startTime < :endTime
          and c.endTime > :startTime
          and c.status not in (
              com.dat.ai_receptionist_web.enums.Training.SessionStatus.CANCELLED,
              com.dat.ai_receptionist_web.enums.Training.SessionStatus.TERMINATED
          )
          and (:excludedSessionId is null or c.classSessionId <> :excludedSessionId)
    """)
    boolean existsOverlappingSessionAtBranch(
            @Param("branchId") Long branchId,
            @Param("sessionDate") LocalDate sessionDate,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime,
            @Param("excludedSessionId") UUID excludedSessionId);
}
