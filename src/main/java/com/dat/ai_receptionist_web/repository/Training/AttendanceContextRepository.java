package com.dat.ai_receptionist_web.repository.Training;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AttendanceContextRepository extends Repository<com.dat.ai_receptionist_web.domain.Training.ClassSession, UUID> {
    @Query(value = """
        with active_sessions as (
            select
                cs.class_session_id,
                cs.course_id,
                cs.session_date,
                cs.start_time,
                cs.end_time,
                cs.course_schedule_id as effective_schedule_id
            from training.class_session cs
            where
                cs.status = 'ACTIVE'
                and (
                    cs.is_attendance_closed = false
                    or (
                        cs.attendance_reopened_until is not null
                        and cs.attendance_reopened_until > current_timestamp
                    )
                )
        ),
        student_candidates as (
            select
                'STUDENT' as "contextType",
                a.class_session_id as "classSessionId",
                se.student_enrollment_id as "participationId",
                null::varchar as "assignmentType",
                a.session_date as "sessionDate",
                a.start_time as "startTime",
                a.end_time as "endTime"
            from active_sessions a
            join training.student_enrollment_schedule ses
              on ses.course_schedule_id = a.effective_schedule_id
             and ses.status = 'ACTIVE'
             and (ses.effective_from is null or a.session_date >= ses.effective_from)
             and (ses.effective_to is null or a.session_date <= ses.effective_to)
            join training.student_enrollment se
              on se.student_enrollment_id = ses.student_enrollment_id
            where
                se.student_person_id = :personId
                and se.status = 'ACTIVE'
                and a.session_date between se.start_date and se.end_date
        ),
        staff_candidates as (
            select
                'STAFF' as "contextType",
                a.class_session_id as "classSessionId",
                csa.course_staff_assignment_id as "participationId",
                csa.assignment_type::varchar as "assignmentType",
                a.session_date as "sessionDate",
                a.start_time as "startTime",
                a.end_time as "endTime"
            from active_sessions a
            join training.course_staff_assignment csa
              on csa.course_schedule_id = a.effective_schedule_id
            where
                csa.staff_person_id = :personId
                and csa.assignment_status = 'ACTIVE'
                and a.session_date >= csa.start_date
                and (csa.end_date is null or a.session_date <= csa.end_date)
        )
        select * from student_candidates
        union all
        select * from staff_candidates
        order by "sessionDate", "startTime", "classSessionId", "participationId"
        """, nativeQuery = true)
    List<CheckInCandidateRow> findCheckInCandidates(@Param("personId") UUID personId);

    @Query(value = """
        with scheduled as (
          select 'STUDENT'::varchar context_type, se.student_enrollment_id participation_id,
                 csa.course_schedule_id, c.name course_name, sch.start_time, sch.end_time
          from training.student_enrollment se
          join training.student_enrollment_schedule ses on ses.student_enrollment_id=se.student_enrollment_id
             and ses.status='ACTIVE' and (ses.effective_from is null or ses.effective_from <= :onDate)
             and (ses.effective_to is null or ses.effective_to >= :onDate)
          join catalog.course_schedule csa on csa.course_schedule_id=ses.course_schedule_id
             and csa.status='ACTIVE' and csa.start_date <= :onDate and (csa.end_date is null or csa.end_date >= :onDate)
          join catalog.class_schedule sch on sch.schedule_id=csa.class_schedule_id and sch.status='ACTIVE'
          join catalog.course c on c.course_id=csa.course_id
          where se.student_person_id=:personId and se.status='ACTIVE' and :onDate between se.start_date and se.end_date
            and sch.weekday=cast(:weekday as varchar)
          union all
          select 'STAFF'::varchar, a.course_staff_assignment_id, a.course_schedule_id, c.name, sch.start_time, sch.end_time
          from training.course_staff_assignment a
          join catalog.course_schedule csa on csa.course_schedule_id=a.course_schedule_id
             and csa.status='ACTIVE' and csa.start_date <= :onDate and (csa.end_date is null or csa.end_date >= :onDate)
          join catalog.class_schedule sch on sch.schedule_id=csa.class_schedule_id and sch.status='ACTIVE'
          join catalog.course c on c.course_id=csa.course_id
          where a.staff_person_id=:personId and a.assignment_status='ACTIVE'
            and a.start_date <= :onDate and (a.end_date is null or a.end_date >= :onDate)
            and sch.weekday=cast(:weekday as varchar)
        )
        select s.context_type as "contextType", s.participation_id as "participationId", s.course_schedule_id as "courseScheduleId",
               s.course_name as "courseName", cs.class_session_id as "classSessionId", :onDate as "sessionDate",
               coalesce(cs.start_time,s.start_time) as "startTime", coalesce(cs.end_time,s.end_time) as "endTime",
               cs.status::varchar as "sessionStatus", coalesce(cs.is_attendance_closed,false) as "attendanceClosed",
               coalesce(sa.session_attendance_id, ct.coach_timesheet_id) as "recordId",
               sa.check_in_time as "attendanceCheckInTime", ct.check_in_time as "timesheetCheckInTime", ct.check_out_time as "checkOutTime"
        from scheduled s
        left join training.class_session cs on cs.course_schedule_id=s.course_schedule_id and cs.session_date=:onDate
        left join training.session_attendance sa on s.context_type='STUDENT' and sa.class_session_id=cs.class_session_id
             and sa.student_enrollment_id=s.participation_id
        left join training.coach_timesheet ct on s.context_type='STAFF' and ct.class_session_id=cs.class_session_id
             and ct.course_staff_assignment_id=s.participation_id
        order by "startTime", "contextType", "participationId"
        """, nativeQuery = true)
    List<AttendanceContextRow> findDailyContexts(@Param("personId") UUID personId, @Param("onDate") java.time.LocalDate onDate,
                                                  @Param("weekday") String weekday);

    interface CheckInCandidateRow {
        String getContextType();
        UUID getClassSessionId();
        UUID getParticipationId();
        String getAssignmentType();
        java.time.LocalDate getSessionDate();
        java.time.LocalTime getStartTime();
        java.time.LocalTime getEndTime();
    }

    interface AttendanceContextRow {
        String getContextType(); UUID getParticipationId(); UUID getCourseScheduleId(); String getCourseName();
        UUID getClassSessionId(); java.time.LocalDate getSessionDate(); java.time.LocalTime getStartTime(); java.time.LocalTime getEndTime();
        String getSessionStatus(); boolean getAttendanceClosed(); UUID getRecordId();
        java.time.LocalDateTime getAttendanceCheckInTime(); java.time.LocalTime getTimesheetCheckInTime(); java.time.LocalTime getCheckOutTime();
    }
}
