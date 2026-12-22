package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.dat.ai_receptionist_web.service.Training.session.ClassSessionService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClassSessionCapabilityTest {

    @Test
    void detailResponseEvaluatesCapabilitiesAndBusinessFlags() {
        ClassSessionRepository repository = mock(ClassSessionRepository.class);
        ClassSessionMapper mapper = mock(ClassSessionMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentRepository assignmentRepo = mock(CourseStaffAssignmentRepository.class);
        SessionAttendanceRepository attendanceRepo = mock(SessionAttendanceRepository.class);
        ClassSessionAccessPolicy policy = new ClassSessionAccessPolicy(assignmentRepo);
        ClassSessionService service = new ClassSessionService(
                repository, mapper, mock(CourseRepository.class), contextResolver, policy, assignmentRepo, attendanceRepo);

        UUID coachPersonId = UUID.randomUUID();
        AccessContext coachCtx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), coachPersonId, null, Set.of("COACH"),
                Set.of("CLASS_SESSION_READ", "CLASS_SESSION_UPDATE", "CLASS_SESSION_DELETE", "SESSION_ATTENDANCE_CREATE"));

        Course course = Course.builder().courseId(UUID.randomUUID()).name("Kids").build();
        CourseSchedule schedule = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(course).build();
        LocalDate futureDate = LocalDate.now().plusDays(2);
        ClassSession session = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(schedule)
                .sessionDate(futureDate)
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .attendanceClosed(false)
                .build();
        ClassSessionRepository.LearningProgressRow row = mock(ClassSessionRepository.LearningProgressRow.class);
        ClassSessionDTO.Response baseResponse = new ClassSessionDTO.Response(
                session.getClassSessionId(), null, ScheduleLevel.BASIC, futureDate,
                SessionStatus.SCHEDULED, false, null, LocalTime.of(18, 0), LocalTime.of(19, 30),
                null, new ClassSessionDTO.LearningProgress(0, 0, 0, 0, 0, 0, 0), null);

        when(contextResolver.current()).thenReturn(coachCtx);
        when(repository.findAccessibleById(session.getClassSessionId(), coachPersonId, false))
                .thenReturn(Optional.of(session));
        when(repository.findLearningProgressByCourseScheduleId(schedule.getCourseScheduleId())).thenReturn(row);
        when(mapper.toResponse(eq(session), any(ClassSessionDTO.LearningProgress.class))).thenReturn(baseResponse);
        when(assignmentRepo.findEffectiveAssignmentsForStaffCourseOnDate(coachPersonId, course.getCourseId(), futureDate))
                .thenReturn(List.of(CourseStaffAssignment.builder()
                        .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE).build()));
        when(attendanceRepo.existsByClassSession_ClassSessionId(session.getClassSessionId())).thenReturn(true);

        ClassSessionDTO.Response result = service.get(session.getClassSessionId());
        assertThat(result.hasOperationalRecords()).isTrue();
        assertThat(result.hasDependentData()).isTrue();
        assertThat(result.capabilities().canTakeAttendance()).isTrue();
        assertThat(result.capabilities().canEdit()).isTrue();
        assertThat(result.capabilities().canCancel()).isTrue();
        assertThat(result.capabilities().canDelete()).isFalse();
        assertThat(result.capabilities().canReopenAttendance()).isFalse();
    }

    @Test
    void calendarBatchEvaluatesCapabilitiesInConstantQueriesWithoutNPlusOne() {
        ClassSessionRepository repository = mock(ClassSessionRepository.class);
        ClassSessionMapper mapper = mock(ClassSessionMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentRepository assignmentRepo = mock(CourseStaffAssignmentRepository.class);
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        ClassSessionAccessPolicy policy = mock(ClassSessionAccessPolicy.class);
        ClassSessionService service = new ClassSessionService(
                repository, mapper, mock(CourseRepository.class), contextResolver, policy, assignmentRepo,
                mock(SessionAttendanceRepository.class));
        ReflectionTestUtils.setField(service, "studentEnrollmentRepository", enrollmentRepo);

        UUID personId = UUID.randomUUID();
        AccessContext ctx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), personId, null, Set.of("COACH"),
                Set.of("CLASS_SESSION_READ", "SESSION_ATTENDANCE_CREATE", "LEAVE_REQUEST_CREATE", "ANNOUNCEMENT_SEND_ASSIGNED"));
        LocalDate fromDate = LocalDate.now().plusDays(1);
        LocalDate toDate = LocalDate.now().plusDays(5);

        Course assignedCourse = Course.builder().courseId(UUID.randomUUID()).name("Assigned").build();
        Course otherCourse = Course.builder().courseId(UUID.randomUUID()).name("Other").build();
        CourseSchedule assignedSchedule = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(assignedCourse).build();
        CourseSchedule otherSchedule = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(otherCourse).build();

        ClassSession s1 = ClassSession.builder()
                .classSessionId(UUID.randomUUID()).course(assignedCourse).courseSchedule(assignedSchedule)
                .sessionDate(fromDate).startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(18, 0))
                .status(SessionStatus.SCHEDULED).attendanceClosed(false).build();
        ClassSession s2 = ClassSession.builder()
                .classSessionId(UUID.randomUUID()).course(assignedCourse).courseSchedule(assignedSchedule)
                .sessionDate(fromDate.plusDays(1)).startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(18, 0))
                .status(SessionStatus.SCHEDULED).attendanceClosed(false).build();
        ClassSession s3 = ClassSession.builder()
                .classSessionId(UUID.randomUUID()).course(otherCourse).courseSchedule(otherSchedule)
                .sessionDate(fromDate.plusDays(2)).startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(18, 0))
                .status(SessionStatus.SCHEDULED).attendanceClosed(false).build();

        when(contextResolver.current()).thenReturn(ctx);
        when(policy.resolveReadScope(ctx)).thenReturn(new TrainingAccessScope(false, false, false, true, false));
        when(repository.findCalendarSessions(fromDate, toDate, personId, false)).thenReturn(List.of(s1, s2, s3));
        when(assignmentRepo.findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(anySet(), eq(fromDate), eq(toDate)))
                .thenReturn(List.of());
        when(assignmentRepo.findEffectiveAssignmentsForStaffCoursesBetween(eq(personId), anySet(), eq(fromDate), eq(toDate)))
                .thenReturn(List.of(CourseStaffAssignment.builder()
                        .courseSchedule(assignedSchedule)
                        .startDate(fromDate.minusDays(5))
                        .endDate(toDate.plusDays(5))
                        .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE)
                        .build()));
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .startDate(fromDate.minusDays(5))
                .endDate(toDate.plusDays(5))
                .schedules(Set.of(StudentEnrollmentSchedule.builder().courseSchedule(otherSchedule).build()))
                .build();
        when(enrollmentRepo.findActiveEnrollmentsForPersonCoursesBetween(eq(personId), anySet(), eq(fromDate), eq(toDate)))
                .thenReturn(List.of(enrollment));

        for (ClassSession s : List.of(s1, s2, s3)) {
            when(mapper.toCalendarResponse(s, null)).thenReturn(new ClassSessionDTO.CalendarResponse(
                    s.getClassSessionId(), s.getCourse().getCourseId(), null, s.getCourse().getName(),
                    s.getSessionDate(), s.getStartTime(), s.getEndTime(), s.getStatus(), s.isAttendanceClosed(), null));
        }

        List<ClassSessionDTO.CalendarResponse> result = service.getCalendar(fromDate, toDate);
        assertThat(result).hasSize(3);
        assertThat(result.get(0).capabilities()).isEqualTo(new ClassSessionDTO.CalendarCapabilities(true, false, true));
        assertThat(result.get(1).capabilities()).isEqualTo(new ClassSessionDTO.CalendarCapabilities(true, false, true));
        assertThat(result.get(2).capabilities()).isEqualTo(new ClassSessionDTO.CalendarCapabilities(false, true, false));

        verify(assignmentRepo, times(1))
                .findEffectiveAssignmentsForStaffCoursesBetween(eq(personId), anySet(), eq(fromDate), eq(toDate));
        verify(enrollmentRepo, times(1))
                .findActiveEnrollmentsForPersonCoursesBetween(eq(personId), anySet(), eq(fromDate), eq(toDate));
    }
}
