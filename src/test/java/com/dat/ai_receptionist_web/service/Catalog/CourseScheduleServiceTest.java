package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleResponseRow;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Training.CourseStaffAssignmentService;
import com.dat.ai_receptionist_web.service.Training.CourseScheduleLearningProgressService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CourseScheduleServiceTest {
    @Test
    void attachesStaffToSchedulesUsingOneBatchLookup() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        CourseScheduleMapper mapper = mock(CourseScheduleMapper.class);
        CourseStaffAssignmentService assignmentService = mock(CourseStaffAssignmentService.class);
        CourseScheduleService service = new CourseScheduleService(
                repository,
                mock(CourseScheduleLinkRepository.class),
                mock(CourseRepository.class),
                mock(BranchRepository.class),
                mapper,
                assignmentService,
                mock(ClassSessionRepository.class),
                mock(CourseStaffAssignmentRepository.class),
                mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleLearningProgressService.class), mock(CourseScheduleTypeChangeService.class), mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class)
        );
        UUID courseId = UUID.randomUUID();
        Course course = Course.builder().courseId(courseId).build();
        CourseSchedule first = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(course).build();
        CourseSchedule second = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(course).build();
        var primary = new CourseStaffAssignmentDTO.BriefResponse(
                UUID.randomUUID(), null, AssignmentType.PRIMARY_COACH);
        CourseScheduleDTO.Response firstResponse = response(first, List.of(primary));
        CourseScheduleDTO.Response secondResponse = response(second, List.of());

        when(repository.findDetailedByCourseId(courseId)).thenReturn(List.of(first, second));
        when(assignmentService.getEffectiveBriefByCourseScheduleIds(any(), any()))
                .thenReturn(Map.of(first.getCourseScheduleId(), List.of(primary)));
        when(mapper.toResponse(first, List.of(primary))).thenReturn(firstResponse);
        when(mapper.toResponse(second, List.of())).thenReturn(secondResponse);

        var result = service.findResponsesByCourseId(courseId);

        assertThat(result).containsExactly(firstResponse, secondResponse);
        verify(assignmentService, times(1)).getEffectiveBriefByCourseScheduleIds(
                eq(List.of(first.getCourseScheduleId(), second.getCourseScheduleId())), any(LocalDate.class));
    }

    @Test
    void deletesUnusedScheduleWhenCourseRetainsAnotherSchedule() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        ClassSessionRepository sessions = mock(ClassSessionRepository.class);
        CourseStaffAssignmentRepository assignments = mock(CourseStaffAssignmentRepository.class);
        StudentEnrollmentScheduleRepository enrollments = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleService service = service(repository, sessions, assignments, enrollments);
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(Course.builder().courseId(courseId).build())
                .build();
        when(repository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(repository.countByCourse_CourseId(courseId)).thenReturn(2L);

        service.delete(scheduleId);

        verify(repository).delete(schedule);
    }

    @Test
    void refusesToDeleteLastScheduleOrScheduleWithReferences() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        ClassSessionRepository sessions = mock(ClassSessionRepository.class);
        CourseStaffAssignmentRepository assignments = mock(CourseStaffAssignmentRepository.class);
        StudentEnrollmentScheduleRepository enrollments = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleService service = service(repository, sessions, assignments, enrollments);
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(Course.builder().courseId(courseId).build())
                .build();
        when(repository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(repository.countByCourse_CourseId(courseId)).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(scheduleId)).isInstanceOf(RuntimeException.class);

        when(repository.countByCourse_CourseId(courseId)).thenReturn(2L);
        when(sessions.existsByCourseSchedule_CourseScheduleId(scheduleId)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(scheduleId)).isInstanceOf(RuntimeException.class);
        verify(repository, never()).delete(schedule);
    }

    @Test
    void refusesToDeleteScheduleReferencedByAssignmentsOrEnrollments() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        ClassSessionRepository sessions = mock(ClassSessionRepository.class);
        CourseStaffAssignmentRepository assignments = mock(CourseStaffAssignmentRepository.class);
        StudentEnrollmentScheduleRepository enrollments = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleService service = service(repository, sessions, assignments, enrollments);
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(Course.builder().courseId(courseId).build())
                .build();
        when(repository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(repository.countByCourse_CourseId(courseId)).thenReturn(2L);
        when(assignments.existsByCourseSchedule_CourseScheduleId(scheduleId)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(scheduleId)).isInstanceOf(RuntimeException.class);

        when(assignments.existsByCourseSchedule_CourseScheduleId(scheduleId)).thenReturn(false);
        when(enrollments.existsByCourseSchedule_CourseScheduleId(scheduleId)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(scheduleId)).isInstanceOf(RuntimeException.class);
        verify(repository, never()).delete(schedule);
    }

    @Test
    void defaultsInactiveEndDateToTodayOrStartDate() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        BranchRepository branches = mock(BranchRepository.class);
        CourseStaffAssignmentService assignmentService = mock(CourseStaffAssignmentService.class);
        CourseRepository courses = mock(CourseRepository.class);
        UUID courseId = UUID.randomUUID();
        when(repository.findCourseIdByScheduleId(any())).thenReturn(Optional.of(courseId));
        when(courses.findByIdForUpdate(courseId)).thenReturn(Optional.of(Course.builder().courseId(courseId).build()));
        CourseScheduleService service = new CourseScheduleService(
                repository, mock(CourseScheduleLinkRepository.class), courses, branches, mock(CourseScheduleMapper.class),
                assignmentService, mock(ClassSessionRepository.class),
                mock(CourseStaffAssignmentRepository.class), mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleLearningProgressService.class), mock(CourseScheduleTypeChangeService.class), mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class));
        UUID id = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder().courseScheduleId(id).status(ScheduleStatus.ACTIVE).build();
        when(repository.findDetailedById(id)).thenReturn(Optional.of(schedule));
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(schedule));
        when(branches.findById(any())).thenReturn(Optional.of(Branch.builder().branchId(1L).build()));
        when(repository.save(schedule)).thenReturn(schedule);
        when(repository.findMutationResponse(eq(id), any())).thenAnswer(inv -> List.of(new CourseScheduleResponseRow(
                id, null, schedule.getStartDate(), schedule.getEndDate(), schedule.getStatus(), schedule.getSessionType(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null)));
        when(assignmentService.getEffectiveBriefByCourseScheduleIds(any(), any())).thenReturn(Map.of());

        LocalDate futureStart = LocalDate.now().plusDays(3);
        service.update(id, new CourseScheduleDTO.UpdateRequest(1L, Weekday.MONDAY, java.time.LocalTime.of(18, 0), java.time.LocalTime.of(19, 30), futureStart, null, ScheduleStatus.INACTIVE, com.dat.ai_receptionist_web.enums.Catalog.SessionType.STANDARD, null));

        assertThat(schedule.getEndDate()).isEqualTo(futureStart);
        assertThat(schedule.getStatus()).isEqualTo(ScheduleStatus.INACTIVE);
    }

    @Test
    void clearsEndDateWhenReactivatingAnInactiveSchedule() {
        CourseScheduleRepository repository = mock(CourseScheduleRepository.class);
        BranchRepository branches = mock(BranchRepository.class);
        CourseStaffAssignmentService assignmentService = mock(CourseStaffAssignmentService.class);
        CourseRepository courses = mock(CourseRepository.class);
        UUID courseId = UUID.randomUUID();
        when(repository.findCourseIdByScheduleId(any())).thenReturn(Optional.of(courseId));
        when(courses.findByIdForUpdate(courseId)).thenReturn(Optional.of(Course.builder().courseId(courseId).build()));
        CourseScheduleService service = new CourseScheduleService(
                repository, mock(CourseScheduleLinkRepository.class), courses, branches, mock(CourseScheduleMapper.class),
                assignmentService, mock(ClassSessionRepository.class),
                mock(CourseStaffAssignmentRepository.class), mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleLearningProgressService.class), mock(CourseScheduleTypeChangeService.class), mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class));
        UUID id = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(id)
                .status(ScheduleStatus.INACTIVE)
                .endDate(LocalDate.now())
                .build();
        when(repository.findDetailedById(id)).thenReturn(Optional.of(schedule));
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(schedule));
        when(branches.findById(any())).thenReturn(Optional.of(Branch.builder().branchId(1L).build()));
        when(repository.save(schedule)).thenReturn(schedule);
        when(repository.findMutationResponse(eq(id), any())).thenAnswer(inv -> List.of(new CourseScheduleResponseRow(
                id, null, schedule.getStartDate(), schedule.getEndDate(), schedule.getStatus(), schedule.getSessionType(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null)));
        when(assignmentService.getEffectiveBriefByCourseScheduleIds(any(), any())).thenReturn(Map.of());

        service.update(id, new CourseScheduleDTO.UpdateRequest(
                1L, Weekday.MONDAY, java.time.LocalTime.of(18, 0), java.time.LocalTime.of(19, 30), LocalDate.now().minusDays(1), LocalDate.now(), ScheduleStatus.ACTIVE, com.dat.ai_receptionist_web.enums.Catalog.SessionType.STANDARD, null));

        assertThat(schedule.getEndDate()).isNull();
        assertThat(schedule.getStatus()).isEqualTo(ScheduleStatus.ACTIVE);
    }

    private CourseScheduleService service(
            CourseScheduleRepository repository,
            ClassSessionRepository sessions,
            CourseStaffAssignmentRepository assignments,
            StudentEnrollmentScheduleRepository enrollments
    ) {
        return new CourseScheduleService(
                repository,
                mock(CourseScheduleLinkRepository.class),
                mock(CourseRepository.class),
                mock(BranchRepository.class),
                mock(CourseScheduleMapper.class),
                mock(CourseStaffAssignmentService.class),
                sessions,
                assignments,
                enrollments,
                mock(CourseScheduleLearningProgressService.class), mock(CourseScheduleTypeChangeService.class), mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class)
        );
    }

    private CourseScheduleDTO.Response response(
            CourseSchedule schedule,
            List<CourseStaffAssignmentDTO.BriefResponse> staff
    ) {
        return new CourseScheduleDTO.Response(
                schedule.getCourseScheduleId(), schedule.getCourse().getCourseId(), null, null, null, null, staff,
                schedule.getStartDate(), schedule.getEndDate(), schedule.getStatus(), schedule.getSessionType(), null, null, null
        );
    }
}
