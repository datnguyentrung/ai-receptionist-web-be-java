package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentScheduleDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StudentEnrollmentScheduleServiceTest {

    @Test
    void createLocksStudentPersonBeforeReadingEnrollmentAndChecksFullEnrollmentRange() {
        EnrollmentQuotaService quotaService = mock(EnrollmentQuotaService.class);
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        StudentEnrollmentScheduleRepository linkRepo = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleRepository scheduleRepo = mock(CourseScheduleRepository.class);
        StudentEnrollmentScheduleMapper mapper = mock(StudentEnrollmentScheduleMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        StudentEnrollmentScheduleService service = new StudentEnrollmentScheduleService(
                quotaService, enrollmentRepo, linkRepo, scheduleRepo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class), mapper, contextResolver, accessPolicy, roleGuard);

        UUID enrollmentId = UUID.randomUUID();
        UUID studentPersonId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 12, 31);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        Course course = Course.builder().courseId(courseId).build();
        TrainingPlan plan = TrainingPlan.builder().course(course).build();
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(enrollmentId)
                .studentPerson(Person.builder().personId(studentPersonId).build())
                .coursePurchase(CoursePurchase.builder().trainingPlan(plan).build())
                .startDate(start)
                .endDate(end)
                .status(StudentEnrollmentStatus.ACTIVE)
                .build();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(course)
                .status(ScheduleStatus.ACTIVE)
                .sessionType(SessionType.STANDARD)
                .startDate(start.minusDays(5))
                .build();

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepo.findStudentPersonIdById(enrollmentId)).thenReturn(Optional.of(studentPersonId));
        when(enrollmentRepo.findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false))
                .thenReturn(Optional.of(enrollment));
        when(linkRepo.existsByStudentEnrollment_StudentEnrollmentIdAndCourseSchedule_CourseScheduleId(enrollmentId, scheduleId))
                .thenReturn(false);
        when(scheduleRepo.findDetailedForUsage(List.of(scheduleId))).thenReturn(List.of(schedule));
        when(linkRepo.findEffectiveByEnrollmentAndDate(enrollmentId, start)).thenReturn(List.of());
        when(quotaService.weeklyQuota(enrollment, start, SessionType.STANDARD)).thenReturn(2L);
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);

        assertThatThrownBy(() -> service.create(enrollmentId, new StudentEnrollmentScheduleDTO.UpsertRequest(scheduleId)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        var order = inOrder(enrollmentRepo, roleGuard);
        order.verify(enrollmentRepo).findStudentPersonIdById(enrollmentId);
        order.verify(roleGuard).lockPerson(studentPersonId);
        order.verify(enrollmentRepo).findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false);
        order.verify(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.ACTIVE);
        verify(linkRepo, never()).save(any());
    }

    @Test
    void updateByIdLocksStudentPersonBeforeReadingEnrollmentAndChecksFullEnrollmentRange() {
        EnrollmentQuotaService quotaService = mock(EnrollmentQuotaService.class);
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        StudentEnrollmentScheduleRepository linkRepo = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleRepository scheduleRepo = mock(CourseScheduleRepository.class);
        StudentEnrollmentScheduleMapper mapper = mock(StudentEnrollmentScheduleMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        StudentEnrollmentScheduleService service = new StudentEnrollmentScheduleService(
                quotaService, enrollmentRepo, linkRepo, scheduleRepo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class), mapper, contextResolver, accessPolicy, roleGuard);

        UUID enrollmentId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        UUID studentPersonId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID oldScheduleId = UUID.randomUUID();
        UUID newScheduleId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 12, 31);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        Course course = Course.builder().courseId(courseId).build();
        TrainingPlan plan = TrainingPlan.builder().course(course).build();
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(enrollmentId)
                .studentPerson(Person.builder().personId(studentPersonId).build())
                .coursePurchase(CoursePurchase.builder().trainingPlan(plan).build())
                .startDate(start)
                .endDate(end)
                .status(StudentEnrollmentStatus.PENDING_START)
                .build();
        CourseSchedule oldSchedule = CourseSchedule.builder()
                .courseScheduleId(oldScheduleId).course(course).sessionType(SessionType.STANDARD).build();
        CourseSchedule newSchedule = CourseSchedule.builder()
                .courseScheduleId(newScheduleId).course(course).status(ScheduleStatus.ACTIVE)
                .sessionType(SessionType.STANDARD).startDate(start.minusDays(5)).build();
        StudentEnrollmentSchedule link = StudentEnrollmentSchedule.builder()
                .studentEnrollmentScheduleId(linkId).studentEnrollment(enrollment).courseSchedule(oldSchedule).build();

        when(linkRepo.findStudentEnrollmentIdById(linkId)).thenReturn(Optional.of(enrollmentId));
        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepo.findStudentPersonIdById(enrollmentId)).thenReturn(Optional.of(studentPersonId));
        when(enrollmentRepo.findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false))
                .thenReturn(Optional.of(enrollment));
        when(linkRepo.findDetailedByStudentEnrollmentIdAndId(enrollmentId, linkId)).thenReturn(Optional.of(link));
        when(linkRepo.existsByStudentEnrollment_StudentEnrollmentIdAndCourseSchedule_CourseScheduleId(enrollmentId, newScheduleId))
                .thenReturn(false);
        when(scheduleRepo.findDetailedForUsage(List.of(newScheduleId))).thenReturn(List.of(newSchedule));
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.PENDING_START);

        assertThatThrownBy(() -> service.update(linkId, new StudentEnrollmentScheduleDTO.UpdateRequest(newScheduleId)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        var order = inOrder(linkRepo, enrollmentRepo, roleGuard);
        order.verify(linkRepo).findStudentEnrollmentIdById(linkId);
        order.verify(enrollmentRepo).findStudentPersonIdById(enrollmentId);
        order.verify(roleGuard).lockPerson(studentPersonId);
        order.verify(enrollmentRepo).findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false);
        order.verify(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(courseId), start, end, StudentEnrollmentStatus.PENDING_START);
        verify(linkRepo, never()).save(any());
    }

    @Test
    void deleteOnlyRemovesLinkAndDoesNotInvokeRoleGuard() {
        EnrollmentQuotaService quotaService = mock(EnrollmentQuotaService.class);
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        StudentEnrollmentScheduleRepository linkRepo = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleRepository scheduleRepo = mock(CourseScheduleRepository.class);
        StudentEnrollmentScheduleMapper mapper = mock(StudentEnrollmentScheduleMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        StudentEnrollmentScheduleService service = new StudentEnrollmentScheduleService(
                quotaService, enrollmentRepo, linkRepo, scheduleRepo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class), mapper, contextResolver, accessPolicy, roleGuard);

        UUID enrollmentId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        StudentEnrollment enrollment = StudentEnrollment.builder().studentEnrollmentId(enrollmentId).build();
        StudentEnrollmentSchedule link = StudentEnrollmentSchedule.builder()
                .studentEnrollmentScheduleId(linkId).studentEnrollment(enrollment).build();

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveWriteScope(context)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepo.findAccessibleById(enrollmentId, context.userId(), context.activePersonId(), true, false, false, false))
                .thenReturn(Optional.of(enrollment));
        when(linkRepo.findDetailedByStudentEnrollmentIdAndId(enrollmentId, linkId)).thenReturn(Optional.of(link));
        when(linkRepo.countByStudentEnrollment_StudentEnrollmentId(enrollmentId)).thenReturn(2L);

        service.delete(enrollmentId, linkId);

        verify(linkRepo).delete(link);
        verifyNoInteractions(roleGuard);
    }
}
