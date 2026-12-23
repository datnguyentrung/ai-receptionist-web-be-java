package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.EnrollmentScheduleChangeRequest;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.EnrollmentScheduleChangeRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleChangeRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.EnrollmentScheduleChangeRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EnrollmentScheduleChangeRequestServiceTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(UUID userId) {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(3600),
                Map.of("alg", "none"), Map.of("userId", userId.toString(), "sub", userId.toString()));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, null, List.of()));
    }

    @Test
    void approveLocksPersonBeforePendingLockAndSkipsExistsForSameCourseChange() {
        EnrollmentScheduleChangeRequestRepository requestRepo = mock(EnrollmentScheduleChangeRequestRepository.class);
        StudentEnrollmentScheduleRepository linkRepo = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleRepository scheduleRepo = mock(CourseScheduleRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CurrentAccessContextResolver accessResolver = mock(CurrentAccessContextResolver.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        EnrollmentScheduleChangeRequestService service = new EnrollmentScheduleChangeRequestService(
                requestRepo, linkRepo, scheduleRepo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class), userRepo, accessResolver, roleGuard);

        UUID requestId = UUID.randomUUID();
        UUID studentPersonId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        LocalDate start = LocalDate.now().minusDays(2);
        LocalDate effectiveFrom = LocalDate.now().plusDays(2);
        LocalDate end = LocalDate.now().plusMonths(1);

        authenticateAs(adminUserId);
        Course course = Course.builder().courseId(courseId).capacity(20).build();
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(UUID.randomUUID())
                .studentPerson(Person.builder().personId(studentPersonId).fullName("Student").build())
                .coursePurchase(CoursePurchase.builder().trainingPlan(TrainingPlan.builder().course(course).build()).build())
                .startDate(start).endDate(end).status(StudentEnrollmentStatus.ACTIVE).build();
        CourseSchedule currentSchedule = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(course).weekday(Weekday.MONDAY)
                .startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 0))
                .sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(start).build();
        CourseSchedule targetSchedule = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(course).weekday(Weekday.WEDNESDAY)
                .startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 0))
                .sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(start).build();
        StudentEnrollmentSchedule currentLink = StudentEnrollmentSchedule.builder()
                .studentEnrollmentScheduleId(UUID.randomUUID())
                .studentEnrollment(enrollment).courseSchedule(currentSchedule)
                .effectiveFrom(start).effectiveTo(end).build();
        EnrollmentScheduleChangeRequest changeRequest = EnrollmentScheduleChangeRequest.builder()
                .enrollmentScheduleChangeRequestId(requestId)
                .currentSchedule(currentLink)
                .targetCourseSchedule(targetSchedule)
                .effectiveFrom(effectiveFrom)
                .status(EnrollmentScheduleChangeRequestStatus.PENDING)
                .requestedByUser(User.builder().userId(UUID.randomUUID()).build())
                .build();

        when(accessResolver.current()).thenReturn(new AccessContext(adminUserId, null, null, null, Set.of(SystemRoleDefinition.SUPER_ADMIN.getCode()), Set.of()));
        when(requestRepo.findStudentPersonIdById(requestId)).thenReturn(Optional.of(studentPersonId));
        when(requestRepo.findDetailedByIdForUpdate(requestId)).thenReturn(Optional.of(changeRequest));
        when(linkRepo.findEffectiveByEnrollmentAndDate(enrollment.getStudentEnrollmentId(), effectiveFrom))
                .thenReturn(List.of(currentLink));
        when(linkRepo.findEffectiveByCourseScheduleAndDate(targetSchedule.getCourseScheduleId(), effectiveFrom))
                .thenReturn(List.of());
        when(userRepo.findById(adminUserId)).thenReturn(Optional.of(User.builder().userId(adminUserId).build()));

        var response = service.approve(requestId, new EnrollmentScheduleChangeRequestDTO.ReviewRequest("ok"));

        assertThat(response.status()).isEqualTo(EnrollmentScheduleChangeRequestStatus.APPROVED);
        var order = inOrder(requestRepo, roleGuard);
        order.verify(requestRepo).findStudentPersonIdById(requestId);
        order.verify(roleGuard).lockPerson(studentPersonId);
        order.verify(requestRepo).findDetailedByIdForUpdate(requestId);
        verify(roleGuard, never()).checkNoStaffConflictForStudent(any(), any(), any(), any(), any());
        verify(linkRepo).save(any());
    }

    @Test
    void approveGuardsCrossCourseChangeOverFullEnrollmentPeriod() {
        EnrollmentScheduleChangeRequestRepository requestRepo = mock(EnrollmentScheduleChangeRequestRepository.class);
        StudentEnrollmentScheduleRepository linkRepo = mock(StudentEnrollmentScheduleRepository.class);
        CourseScheduleRepository scheduleRepo = mock(CourseScheduleRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CurrentAccessContextResolver accessResolver = mock(CurrentAccessContextResolver.class);
        CourseParticipationRoleGuard roleGuard = mock(CourseParticipationRoleGuard.class);

        EnrollmentScheduleChangeRequestService service = new EnrollmentScheduleChangeRequestService(
                requestRepo, linkRepo, scheduleRepo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class), userRepo, accessResolver, roleGuard);

        UUID requestId = UUID.randomUUID();
        UUID studentPersonId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();
        UUID oldCourseId = UUID.randomUUID();
        UUID targetCourseId = UUID.randomUUID();
        LocalDate start = LocalDate.now().minusDays(2);
        LocalDate effectiveFrom = LocalDate.now().plusDays(2);
        LocalDate end = LocalDate.now().plusMonths(1);

        Course oldCourse = Course.builder().courseId(oldCourseId).capacity(20).build();
        Course targetCourse = Course.builder().courseId(targetCourseId).capacity(20).build();
        // TrainingPlan references targetCourse while currentSchedule belongs to oldCourse (legacy cross-course case)
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(UUID.randomUUID())
                .studentPerson(Person.builder().personId(studentPersonId).fullName("Student").build())
                .coursePurchase(CoursePurchase.builder().trainingPlan(TrainingPlan.builder().course(targetCourse).build()).build())
                .startDate(start).endDate(end).status(StudentEnrollmentStatus.ACTIVE).build();
        CourseSchedule currentSchedule = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(oldCourse).weekday(Weekday.MONDAY)
                .startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 0))
                .sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(start).build();
        CourseSchedule targetSchedule = CourseSchedule.builder()
                .courseScheduleId(UUID.randomUUID()).course(targetCourse).weekday(Weekday.WEDNESDAY)
                .startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 0))
                .sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(start).build();
        StudentEnrollmentSchedule currentLink = StudentEnrollmentSchedule.builder()
                .studentEnrollmentScheduleId(UUID.randomUUID())
                .studentEnrollment(enrollment).courseSchedule(currentSchedule)
                .effectiveFrom(start).effectiveTo(end).build();
        EnrollmentScheduleChangeRequest changeRequest = EnrollmentScheduleChangeRequest.builder()
                .enrollmentScheduleChangeRequestId(requestId)
                .currentSchedule(currentLink)
                .targetCourseSchedule(targetSchedule)
                .effectiveFrom(effectiveFrom)
                .status(EnrollmentScheduleChangeRequestStatus.PENDING)
                .requestedByUser(User.builder().userId(UUID.randomUUID()).build())
                .build();

        when(accessResolver.current()).thenReturn(new AccessContext(adminUserId, null, null, null, Set.of(SystemRoleDefinition.SUPER_ADMIN.getCode()), Set.of()));
        when(requestRepo.findStudentPersonIdById(requestId)).thenReturn(Optional.of(studentPersonId));
        when(requestRepo.findDetailedByIdForUpdate(requestId)).thenReturn(Optional.of(changeRequest));
        when(linkRepo.findEffectiveByEnrollmentAndDate(enrollment.getStudentEnrollmentId(), effectiveFrom))
                .thenReturn(List.of(currentLink));
        when(linkRepo.findEffectiveByCourseScheduleAndDate(targetSchedule.getCourseScheduleId(), effectiveFrom))
                .thenReturn(List.of());
        doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
                .when(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(targetCourseId), start, end, StudentEnrollmentStatus.ACTIVE);

        assertThatThrownBy(() -> service.approve(requestId, new EnrollmentScheduleChangeRequestDTO.ReviewRequest("ok")))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        verify(roleGuard).checkNoStaffConflictForStudent(studentPersonId, List.of(targetCourseId), start, end, StudentEnrollmentStatus.ACTIVE);
        verify(linkRepo, never()).save(any());
    }
}
