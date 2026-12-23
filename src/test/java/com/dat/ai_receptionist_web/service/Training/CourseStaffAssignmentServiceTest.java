package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.CourseStaffAssignmentMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Training.access.CourseStaffAssignmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CourseStaffAssignmentServiceTest {
    @Test
    void acceptsNullNoteInCreateRequest() {
        var request = new CourseStaffAssignmentDTO.CreateRequest(
                UUID.randomUUID(), UUID.randomUUID(), AssignmentType.TEACHING_ASSISTANT,
                LocalDate.of(2026, 10, 17), null, CourseStaffAssignmentStatus.ACTIVE, null);

        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            assertThat(validatorFactory.getValidator().validate(request)).isEmpty();
        }
    }

    @Test
    void createRejectsOverlappingPrimaryCoachAssignment() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        UUID scheduleId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 16);
        LocalDate end = LocalDate.of(2026, 11, 16);
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository,
                mock(CourseStaffAssignmentMapper.class),
                mock(PersonRepository.class),
                scheduleRepository,
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                mock(CourseParticipationRoleGuard.class)
        );
        when(contextResolver.current()).thenReturn(context);
        when(scheduleRepository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(repository.existsOverlappingPrimaryAssignment(scheduleId, start, end, null)).thenReturn(true);

        var request = new CourseStaffAssignmentDTO.CreateRequest(
                personId, scheduleId, AssignmentType.PRIMARY_COACH, start, end,
                CourseStaffAssignmentStatus.ACTIVE, "");

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(TrainingErrorCode.PRIMARY_COACH_ASSIGNMENT_CONFLICT));
        verify(repository, never()).save(any());
    }

    @Test
    void createBatchRejectsWhenAnyScheduleConflictsAndSavesNothing() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        UUID firstScheduleId = UUID.randomUUID();
        UUID secondScheduleId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 16);
        LocalDate end = LocalDate.of(2026, 11, 16);
        CourseSchedule firstSchedule = CourseSchedule.builder()
                .courseScheduleId(firstScheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        CourseSchedule secondSchedule = CourseSchedule.builder()
                .courseScheduleId(secondScheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        Person staff = Person.builder().personId(personId).fullName("Coach").build();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository,
                mock(CourseStaffAssignmentMapper.class),
                personRepository,
                scheduleRepository,
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                mock(CourseParticipationRoleGuard.class)
        );
        when(contextResolver.current()).thenReturn(context);
        when(personRepository.findById(personId)).thenReturn(Optional.of(staff));
        when(scheduleRepository.findDetailedById(firstScheduleId)).thenReturn(Optional.of(firstSchedule));
        when(scheduleRepository.findDetailedById(secondScheduleId)).thenReturn(Optional.of(secondSchedule));
        when(repository.existsOverlappingPrimaryAssignment(firstScheduleId, start, end, null)).thenReturn(false);
        when(repository.existsOverlappingPrimaryAssignment(secondScheduleId, start, end, null)).thenReturn(true);

        var request = new CourseStaffAssignmentDTO.BatchCreateRequest(
                personId, List.of(firstScheduleId, secondScheduleId), AssignmentType.PRIMARY_COACH, start, end,
                CourseStaffAssignmentStatus.ACTIVE, null);

        assertThatThrownBy(() -> service.createBatch(request))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(TrainingErrorCode.PRIMARY_COACH_ASSIGNMENT_CONFLICT));
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void createBatchDeduplicatesScheduleIdsAndSavesAll() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CourseStaffAssignmentMapper mapper = mock(CourseStaffAssignmentMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        UUID firstScheduleId = UUID.randomUUID();
        UUID secondScheduleId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 16);
        LocalDate end = LocalDate.of(2026, 11, 16);
        CourseSchedule firstSchedule = CourseSchedule.builder()
                .courseScheduleId(firstScheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        CourseSchedule secondSchedule = CourseSchedule.builder()
                .courseScheduleId(secondScheduleId)
                .course(Course.builder().courseId(courseId).build())
                .startDate(LocalDate.of(2026, 1, 1))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        Person staff = Person.builder().personId(personId).fullName("Coach").build();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository,
                mapper,
                personRepository,
                scheduleRepository,
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                mock(CourseParticipationRoleGuard.class)
        );
        when(contextResolver.current()).thenReturn(context);
        when(personRepository.findById(personId)).thenReturn(Optional.of(staff));
        when(scheduleRepository.findDetailedById(firstScheduleId)).thenReturn(Optional.of(firstSchedule));
        when(scheduleRepository.findDetailedById(secondScheduleId)).thenReturn(Optional.of(secondSchedule));
        when(repository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any())).thenReturn(mock(CourseStaffAssignmentDTO.Response.class));

        var request = new CourseStaffAssignmentDTO.BatchCreateRequest(
                personId, List.of(firstScheduleId, secondScheduleId, firstScheduleId),
                AssignmentType.ASSISTANT_COACH, start, end,
                CourseStaffAssignmentStatus.ACTIVE, "batch");

        var result = service.createBatch(request);

        assertThat(result).hasSize(2);
        verify(repository).saveAll(argThat(list -> {
            var items = (List<CourseStaffAssignment>) list;
            return items.size() == 2
                    && items.get(0).getCourseSchedule().getCourseScheduleId().equals(firstScheduleId)
                    && items.get(1).getCourseSchedule().getCourseScheduleId().equals(secondScheduleId);
        }));
    }

    @Test
    void groupsEffectiveStaffByScheduleAndOrdersRolesWithPrimaryCoachFirst() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseStaffAssignmentMapper mapper = mock(CourseStaffAssignmentMapper.class);
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository,
                mapper,
                mock(PersonRepository.class),
                mock(CourseScheduleRepository.class),
                mock(PersonCodePolicy.class),
                mock(CurrentAccessContextResolver.class),
                mock(CourseStaffAssignmentAccessPolicy.class),
                mock(CourseScheduleLearningProgressService.class),
                mock(CourseParticipationRoleGuard.class)
        );
        LocalDate today = LocalDate.of(2026, 10, 16);
        UUID firstScheduleId = UUID.randomUUID();
        UUID secondScheduleId = UUID.randomUUID();
        CourseStaffAssignment manager = assignment(firstScheduleId, "Manager", AssignmentType.MANAGER);
        CourseStaffAssignment assistant = assignment(firstScheduleId, "Assistant", AssignmentType.ASSISTANT_COACH);
        CourseStaffAssignment primary = assignment(firstScheduleId, "Primary", AssignmentType.PRIMARY_COACH);
        CourseStaffAssignment teachingAssistant = assignment(secondScheduleId, "Teaching", AssignmentType.TEACHING_ASSISTANT);

        when(repository.findEffectiveByCourseScheduleIdsAndDate(List.of(firstScheduleId, secondScheduleId), today))
                .thenReturn(List.of(manager, teachingAssistant, assistant, primary));
        for (CourseStaffAssignment assignment : List.of(manager, assistant, primary, teachingAssistant)) {
            when(mapper.toBriefResponse(assignment)).thenReturn(new CourseStaffAssignmentDTO.BriefResponse(
                    assignment.getCourseStaffAssignmentId(),
                    null,
                    assignment.getAssignmentType()
            ));
        }

        var result = service.getEffectiveBriefByCourseScheduleIds(
                List.of(firstScheduleId, secondScheduleId), today);

        assertThat(result.get(firstScheduleId))
                .extracting(CourseStaffAssignmentDTO.BriefResponse::assignmentType)
                .containsExactly(AssignmentType.PRIMARY_COACH, AssignmentType.ASSISTANT_COACH, AssignmentType.MANAGER);
        assertThat(result.get(secondScheduleId))
                .extracting(CourseStaffAssignmentDTO.BriefResponse::assignmentType)
                .containsExactly(AssignmentType.TEACHING_ASSISTANT);
    }

    @Test
    void deleteRemovesAssignmentPermanently() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository,
                mock(CourseStaffAssignmentMapper.class),
                mock(PersonRepository.class),
                mock(CourseScheduleRepository.class),
                mock(PersonCodePolicy.class),
                contextResolver,
                accessPolicy,
                mock(CourseScheduleLearningProgressService.class),
                mock(CourseParticipationRoleGuard.class)
        );
        UUID assignmentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(true, false, false, false, false);
        CourseStaffAssignment assignment = CourseStaffAssignment.builder()
                .courseStaffAssignmentId(assignmentId)
                .courseSchedule(CourseSchedule.builder().course(Course.builder().courseId(courseId).build()).build())
                .startDate(LocalDate.of(2026, 10, 1))
                .build();
        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(scope);
        when(repository.findAccessibleById(assignmentId, context.activePersonId(), true, false, false))
                .thenReturn(Optional.of(assignment));

        service.delete(assignmentId);

        verify(repository).delete(assignment);
    }

    @Test
    void createBatchGuardsDistinctCourseIdsOnceAndRejectsOnRoleConflict() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);
        UUID firstScheduleId = UUID.randomUUID();
        UUID secondScheduleId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 16);
        LocalDate end = LocalDate.of(2026, 11, 16);
        Course course = Course.builder().courseId(courseId).build();
        CourseSchedule firstSchedule = CourseSchedule.builder()
                .courseScheduleId(firstScheduleId).course(course).startDate(LocalDate.of(2026, 1, 1)).build();
        CourseSchedule secondSchedule = CourseSchedule.builder()
                .courseScheduleId(secondScheduleId).course(course).startDate(LocalDate.of(2026, 1, 1)).build();
        Person staff = Person.builder().personId(personId).fullName("Coach").build();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository, mock(CourseStaffAssignmentMapper.class), personRepository, scheduleRepository,
                mock(PersonCodePolicy.class), contextResolver, accessPolicy,
                mock(CourseScheduleLearningProgressService.class), roleGuard);

        when(contextResolver.current()).thenReturn(context);
        when(personRepository.findById(personId)).thenReturn(Optional.of(staff));
        when(scheduleRepository.findDetailedById(firstScheduleId)).thenReturn(Optional.of(firstSchedule));
        when(scheduleRepository.findDetailedById(secondScheduleId)).thenReturn(Optional.of(secondSchedule));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).assertNoStudentConflictForStaff(personId, Set.of(courseId), start, end, CourseStaffAssignmentStatus.ACTIVE);

        var request = new CourseStaffAssignmentDTO.BatchCreateRequest(
                personId, List.of(firstScheduleId, secondScheduleId), AssignmentType.ASSISTANT_COACH,
                start, end, CourseStaffAssignmentStatus.ACTIVE, null);

        assertThatThrownBy(() -> service.createBatch(request))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));
        verify(roleGuard, times(1)).assertNoStudentConflictForStaff(personId, Set.of(courseId), start, end, CourseStaffAssignmentStatus.ACTIVE);
        verify(repository, never()).saveAll(anyList());
    }

    @Test
    void updateLocksOldAndNewStaffPersonsBeforeReadingAndChecksConflict() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);
        UUID assignmentId = UUID.randomUUID();
        UUID oldPersonId = UUID.randomUUID();
        UUID newPersonId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 11, 1);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(true, false, false, false, false);
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId).course(Course.builder().courseId(courseId).build())
                .startDate(start.minusDays(1)).build();
        CourseStaffAssignment existing = CourseStaffAssignment.builder()
                .courseStaffAssignmentId(assignmentId)
                .staffPerson(Person.builder().personId(oldPersonId).build())
                .courseSchedule(schedule).startDate(start).build();
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository, mock(CourseStaffAssignmentMapper.class), personRepository, scheduleRepository,
                mock(PersonCodePolicy.class), contextResolver, accessPolicy,
                mock(CourseScheduleLearningProgressService.class), roleGuard);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(scope);
        when(repository.findStaffPersonIdById(assignmentId)).thenReturn(Optional.of(oldPersonId));
        when(repository.findAccessibleById(assignmentId, context.activePersonId(), true, false, false))
                .thenReturn(Optional.of(existing));
        when(scheduleRepository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(personRepository.findById(newPersonId)).thenReturn(Optional.of(Person.builder().personId(newPersonId).build()));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStudentConflictForStaff(newPersonId, List.of(courseId), start, end, CourseStaffAssignmentStatus.ACTIVE);

        var request = new CourseStaffAssignmentDTO.UpdateRequest(
                newPersonId, scheduleId, AssignmentType.ASSISTANT_COACH, start, end, CourseStaffAssignmentStatus.ACTIVE, null);

        assertThatThrownBy(() -> service.update(assignmentId, request))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        var order = inOrder(repository, roleGuard);
        order.verify(repository).findStaffPersonIdById(assignmentId);
        order.verify(roleGuard).lockPersons(List.of(oldPersonId, newPersonId));
        order.verify(repository).findAccessibleById(assignmentId, context.activePersonId(), true, false, false);
        order.verify(roleGuard).checkNoStudentConflictForStaff(newPersonId, List.of(courseId), start, end, CourseStaffAssignmentStatus.ACTIVE);
        verify(repository, never()).save(any());
    }

    @Test
    void endLocksStaffPersonAndGuardsEndedStatusAgainstStudentConflict() {
        CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        CourseStaffAssignmentAccessPolicy accessPolicy = mock(CourseStaffAssignmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);
        UUID assignmentId = UUID.randomUUID();
        UUID staffPersonId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        LocalDate start = LocalDate.now().minusDays(10);
        LocalDate expectedEnd = LocalDate.now();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(true, false, false, false, false);
        CourseStaffAssignment existing = CourseStaffAssignment.builder()
                .courseStaffAssignmentId(assignmentId)
                .staffPerson(Person.builder().personId(staffPersonId).build())
                .courseSchedule(CourseSchedule.builder().course(Course.builder().courseId(courseId).build()).build())
                .startDate(start)
                .assignmentStatus(CourseStaffAssignmentStatus.CANCELLED)
                .build();
        CourseStaffAssignmentService service = new CourseStaffAssignmentService(
                repository, mock(CourseStaffAssignmentMapper.class), mock(PersonRepository.class),
                mock(CourseScheduleRepository.class), mock(PersonCodePolicy.class), contextResolver,
                accessPolicy, mock(CourseScheduleLearningProgressService.class), roleGuard);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(scope);
        when(repository.findStaffPersonIdById(assignmentId)).thenReturn(Optional.of(staffPersonId));
        when(repository.findAccessibleById(assignmentId, context.activePersonId(), true, false, false))
                .thenReturn(Optional.of(existing));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStudentConflictForStaff(staffPersonId, List.of(courseId), start, expectedEnd, CourseStaffAssignmentStatus.ENDED);

        assertThatThrownBy(() -> service.end(assignmentId))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        var order = inOrder(repository, roleGuard);
        order.verify(repository).findStaffPersonIdById(assignmentId);
        order.verify(roleGuard).lockPerson(staffPersonId);
        order.verify(repository).findAccessibleById(assignmentId, context.activePersonId(), true, false, false);
        order.verify(roleGuard).checkNoStudentConflictForStaff(staffPersonId, List.of(courseId), start, expectedEnd, CourseStaffAssignmentStatus.ENDED);
        verify(repository, never()).save(any());
    }

    private CourseStaffAssignment assignment(UUID scheduleId, String name, AssignmentType type) {
        return CourseStaffAssignment.builder()
                .courseStaffAssignmentId(UUID.randomUUID())
                .courseSchedule(CourseSchedule.builder().courseScheduleId(scheduleId).build())
                .staffPerson(Person.builder().personId(UUID.randomUUID()).fullName(name).build())
                .assignmentType(type)
                .build();
    }
}
