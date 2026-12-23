package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentDTO;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentEnrollmentServiceTest {
    @Test
    void listLoadsEnrollmentSchedulesInOneBatchInsteadOfPerEnrollment() {
        StudentEnrollmentRepository enrollmentRepository = mock(StudentEnrollmentRepository.class);
        StudentEnrollmentScheduleRepository enrollmentScheduleRepository = mock(StudentEnrollmentScheduleRepository.class);
        StudentEnrollmentMapper enrollmentMapper = mock(StudentEnrollmentMapper.class);
        CourseScheduleMapper courseScheduleMapper = mock(CourseScheduleMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        UUID enrollmentId = UUID.randomUUID();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        StudentEnrollment enrollment = StudentEnrollment.builder().studentEnrollmentId(enrollmentId).build();
        StudentEnrollmentSchedule link = StudentEnrollmentSchedule.builder()
                .studentEnrollment(enrollment)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .build();
        Pageable pageable = Pageable.unpaged();
        LocalDate from = LocalDate.now().minusDays(1);
        LocalDate to = LocalDate.now();
        StudentEnrollmentDTO.SimpleResponse response = new StudentEnrollmentDTO.SimpleResponse(
                enrollmentId, null, null, List.of(), from, to, null);
        var simpleSchedule = new CourseScheduleDTO.SimpleResponse(
                link.getCourseSchedule().getCourseScheduleId(),
                new CourseDTO.BriefResponse(UUID.randomUUID(), "Course A", null, 0, 0, null, null, null, null),
                null, null, null, null, from, null, null,
                com.dat.ai_receptionist_web.enums.Catalog.SessionType.STANDARD, null, null);
        CourseScheduleLearningProgressService learningProgressService = mock(CourseScheduleLearningProgressService.class);
        var learningProgress = new com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress(
                5, 0, 0, 0, 0, 0, 5);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(
                new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepository.findAccessible(
                eq(context.userId()), eq(context.activePersonId()), eq(true), eq(false), eq(false), eq(false),
                eq(from), eq(to), isNull(), isNull(), isNull(), eq(""), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(enrollment)));
        when(enrollmentScheduleRepository.findDetailedByStudentEnrollmentIds(List.of(enrollmentId)))
                .thenReturn(List.of(link));
        when(courseScheduleMapper.toSimpleResponse(link.getCourseSchedule())).thenReturn(simpleSchedule);
        when(learningProgressService.getByCourseScheduleIds(anyList())).thenReturn(Map.of(
                simpleSchedule.courseScheduleId(), learningProgress));
        when(courseScheduleMapper.withLearningProgress(simpleSchedule, learningProgress)).thenReturn(simpleSchedule);
        when(enrollmentMapper.toSimpleResponse(eq(enrollment), anyList())).thenReturn(response);

        StudentEnrollmentService service = new StudentEnrollmentService(
                enrollmentRepository,
                mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class),
                enrollmentMapper,
                mock(PersonRepository.class),
                mock(CoursePurchaseRepository.class),
                mock(CourseScheduleRepository.class),
                mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                enrollmentScheduleRepository,
                courseScheduleMapper,
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                learningProgressService,
                mock(CourseParticipationRoleGuard.class));

        var result = service.list(from, to, null, null, null, null, pageable);

        assertThat(result.getContent()).containsExactly(response);
        verify(enrollmentScheduleRepository).findDetailedByStudentEnrollmentIds(List.of(enrollmentId));
        verify(enrollmentMapper).toSimpleResponse(eq(enrollment), anyList());
        verify(enrollmentMapper, never()).toSimpleResponse(enrollment);
    }

    @Test
    void createGuardsDistinctCourseIdsAndAbortsOnRoleConflict() {
        StudentEnrollmentRepository enrollmentRepository = mock(StudentEnrollmentRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CoursePurchaseRepository purchaseRepository = mock(CoursePurchaseRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        UUID personId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID schedule1Id = UUID.randomUUID();
        UUID schedule2Id = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 10, 31);
        Course course = Course.builder().courseId(courseId).build();
        CourseSchedule s1 = CourseSchedule.builder().courseScheduleId(schedule1Id).course(course).startDate(start.minusDays(5)).build();
        CourseSchedule s2 = CourseSchedule.builder().courseScheduleId(schedule2Id).course(course).startDate(start.minusDays(5)).build();

        when(contextResolver.current()).thenReturn(new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of()));
        when(personRepository.findById(personId)).thenReturn(Optional.of(Person.builder().personId(personId).build()));
        when(purchaseRepository.findById(purchaseId)).thenReturn(Optional.of(CoursePurchase.builder().coursePurchaseId(purchaseId).build()));
        when(scheduleRepository.findDetailedByIds(any())).thenReturn(List.of(s1, s2));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).assertNoStaffConflictForStudent(personId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);

        StudentEnrollmentService service = new StudentEnrollmentService(
                enrollmentRepository,
                mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class),
                mock(StudentEnrollmentMapper.class),
                personRepository,
                purchaseRepository,
                scheduleRepository,
                mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleMapper.class),
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                roleGuard);

        var request = new StudentEnrollmentDTO.CreateRequest(
                personId, purchaseId, List.of(schedule1Id, schedule2Id), start, end, StudentEnrollmentStatus.ACTIVE);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));
        verify(roleGuard).assertNoStaffConflictForStudent(personId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);
        verify(enrollmentRepository, never()).save(any());
    }

    @Test
    void updateLocksOldAndNewPersonsBeforeReadingEnrollmentAndChecksConflict() {
        StudentEnrollmentRepository enrollmentRepository = mock(StudentEnrollmentRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CoursePurchaseRepository purchaseRepository = mock(CoursePurchaseRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        UUID enrollmentId = UUID.randomUUID();
        UUID oldPersonId = UUID.randomUUID();
        UUID newPersonId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 11, 30);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        StudentEnrollment existing = StudentEnrollment.builder()
                .studentEnrollmentId(enrollmentId)
                .studentPerson(Person.builder().personId(oldPersonId).build())
                .status(StudentEnrollmentStatus.ACTIVE)
                .build();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(start.minusDays(1))
                .build();

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepository.findStudentPersonIdById(enrollmentId)).thenReturn(Optional.of(oldPersonId));
        when(enrollmentRepository.findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false))
                .thenReturn(Optional.of(existing));
        when(personRepository.findById(newPersonId)).thenReturn(Optional.of(Person.builder().personId(newPersonId).build()));
        when(purchaseRepository.findById(purchaseId)).thenReturn(Optional.of(CoursePurchase.builder().coursePurchaseId(purchaseId).build()));
        when(scheduleRepository.findDetailedByIds(any())).thenReturn(List.of(schedule));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStaffConflictForStudent(newPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);

        StudentEnrollmentService service = new StudentEnrollmentService(
                enrollmentRepository,
                mock(com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver.class),
                mock(StudentEnrollmentMapper.class),
                personRepository,
                purchaseRepository,
                scheduleRepository,
                mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleMapper.class),
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                roleGuard);

        var request = new StudentEnrollmentDTO.UpdateRequest(
                newPersonId, purchaseId, List.of(scheduleId), start, end, StudentEnrollmentStatus.ACTIVE);

        assertThatThrownBy(() -> service.update(enrollmentId, request))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        var order = inOrder(enrollmentRepository, roleGuard);
        order.verify(enrollmentRepository).findStudentPersonIdById(enrollmentId);
        order.verify(roleGuard).lockPersons(List.of(oldPersonId, newPersonId));
        order.verify(enrollmentRepository).findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false);
        order.verify(roleGuard).checkNoStaffConflictForStudent(newPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);
        verify(enrollmentRepository, never()).save(any());
    }
}
