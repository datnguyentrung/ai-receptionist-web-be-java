package com.dat.ai_receptionist_web.security;

import com.dat.ai_receptionist_web.controller.Report.AnalyticsController;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.dto.Analytics.StudentMovementAnalyticsDTO;
import com.dat.ai_receptionist_web.dto.Finance.CoursePurchaseDTO;
import com.dat.ai_receptionist_web.dto.Security.LoginRes;
import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeCreateRequest;
import com.dat.ai_receptionist_web.dto.Training.CoachTimesheetDTO;
import com.dat.ai_receptionist_web.dto.Training.SessionAttendanceDTO;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.EvaluationStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.error.code.SparringErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Finance.CoursePurchaseMapper;
import com.dat.ai_receptionist_web.mapper.Security.AuthenticationMapper;
import com.dat.ai_receptionist_web.mapper.Security.RolePermissionMapper;
import com.dat.ai_receptionist_web.mapper.Training.CoachTimesheetMapper;
import com.dat.ai_receptionist_web.mapper.Training.LeaveRequestMapper;
import com.dat.ai_receptionist_web.mapper.Training.SessionAttendanceMapper;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTransactionRepository;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RolePermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CoachTimesheetRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Finance.CoursePurchaseService;
import com.dat.ai_receptionist_web.service.Finance.WalletAccessPolicy;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Security.AuthorizationSnapshot;
import com.dat.ai_receptionist_web.service.Security.PlatformOwnerService;
import com.dat.ai_receptionist_web.service.Security.RolePermissionService;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Sparring.SparringPracticeRoomRegistry;
import com.dat.ai_receptionist_web.service.Sparring.SparringRoomRegistry;
import com.dat.ai_receptionist_web.service.Training.CoachTimesheetService;
import com.dat.ai_receptionist_web.service.Training.EnrollmentQuotaService;
import com.dat.ai_receptionist_web.service.Training.LeaveRequestService;
import com.dat.ai_receptionist_web.service.Training.SessionAttendanceService;
import com.dat.ai_receptionist_web.service.Training.StudentSessionBookingService;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.CoachTimesheetAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.SessionAttendanceAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.dat.ai_receptionist_web.service.Training.command.AttendanceCommandService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class Wave1SecurityFixesTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bg01AndBg02_coursePurchaseEnforcesWalletAccessPolicy() {
        var repo = mock(CoursePurchaseRepository.class);
        var mapper = mock(CoursePurchaseMapper.class);
        var personRepo = mock(PersonRepository.class);
        var planRepo = mock(TrainingPlanRepository.class);
        var txRepo = mock(WalletTransactionRepository.class);
        var contextResolver = mock(CurrentAccessContextResolver.class);
        var guardianCtx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                RelationshipType.GUARDIAN, Set.of("GUARDIAN"), Set.of("COURSE_PURCHASE_CREATE", "COURSE_PURCHASE_READ"));
        when(contextResolver.current()).thenReturn(guardianCtx);

        var service = new CoursePurchaseService(
                new WalletAccessPolicy(), contextResolver, repo, mapper, personRepo, planRepo, txRepo);

        var createReq = new CoursePurchaseDTO.CreateRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> service.create(createReq))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
        assertThatThrownBy(() -> service.list(PageRequest.of(0, 10)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
        verifyNoInteractions(personRepo, planRepo, txRepo);

        UUID otherStudentId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        CoursePurchase purchase = new CoursePurchase();
        purchase.setStudentPerson(Person.builder().personId(otherStudentId).build());
        when(repo.findById(purchaseId)).thenReturn(Optional.of(purchase));
        assertThatThrownBy(() -> service.get(purchaseId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
    }

    @Test
    void bg03_sessionAttendanceWriteMethodsEnforceClassSessionAccessPolicy() {
        var repo = mock(SessionAttendanceRepository.class);
        var mapper = mock(SessionAttendanceMapper.class);
        var sessionRepo = mock(ClassSessionRepository.class);
        var contextResolver = mock(CurrentAccessContextResolver.class);
        var attendancePolicy = mock(SessionAttendanceAccessPolicy.class);
        var classSessionPolicy = mock(ClassSessionAccessPolicy.class);
        var service = new SessionAttendanceService(
                repo, mapper, sessionRepo, mock(StudentEnrollmentRepository.class),
                mock(PersonRepository.class), mock(CourseStaffAssignmentRepository.class),
                mock(PersonCodePolicy.class), contextResolver, attendancePolicy, classSessionPolicy,
                mock(AttendanceCommandService.class), new ObjectMapper(), mock(NotificationEngine.class));

        AccessContext coachCtx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of("COACH"),
                Set.of("SESSION_ATTENDANCE_UPDATE", "SESSION_ATTENDANCE_DELETE"));
        when(contextResolver.current()).thenReturn(coachCtx);

        UUID courseId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 12, 20);
        ClassSession session = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(Course.builder().courseId(courseId).build())
                .sessionDate(date)
                .build();
        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(UUID.randomUUID())
                .classSession(session)
                .build();
        when(repo.findById(attendance.getSessionAttendanceId())).thenReturn(Optional.of(attendance));
        when(repo.findEvaluationUpdateById(attendance.getSessionAttendanceId())).thenReturn(Optional.of(attendance));
        when(sessionRepo.findById(session.getClassSessionId())).thenReturn(Optional.of(session));
        doThrow(new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE))
                .when(classSessionPolicy).requireCanManage(coachCtx, courseId, date);

        assertThatThrownBy(() -> service.updateStatus(
                attendance.getSessionAttendanceId(),
                new SessionAttendanceDTO.UpdateStatusRequest(AttendanceStatus.PRESENT, LocalDateTime.now())))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);

        assertThatThrownBy(() -> service.updateEvaluation(
                attendance.getSessionAttendanceId(),
                new SessionAttendanceDTO.UpdateEvaluationRequest(EvaluationStatus.GOOD, "ok")))
                .isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> service.delete(attendance.getSessionAttendanceId()))
                .isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> service.batchInit(
                new SessionAttendanceDTO.BatchInitRequest(session.getClassSessionId())))
                .isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> service.quickCheckIn(
                new SessionAttendanceDTO.QuickCheckInRequest(session.getClassSessionId(), UUID.randomUUID(), null)))
                .isInstanceOf(ApiException.class);

        verify(repo, never()).delete(any(SessionAttendance.class));
        verify(repo, never()).save(any());
    }

    @Test
    void bg04_studentSessionBookingChecksEnrollmentAccessibility() {
        var enrollmentRepo = mock(StudentEnrollmentRepository.class);
        var bookingRepo = mock(StudentSessionBookingRepository.class);
        var contextResolver = mock(CurrentAccessContextResolver.class);
        var policy = new StudentEnrollmentAccessPolicy(mock(CourseStaffAssignmentRepository.class));
        var service = new StudentSessionBookingService(
                enrollmentRepo, mock(ClassSessionRepository.class), bookingRepo,
                mock(EnrollmentQuotaService.class), contextResolver, policy);

        AccessContext studentCtx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                null, Set.of("STUDENT"), Set.of("STUDENT_ENROLLMENT_READ"));
        when(contextResolver.current()).thenReturn(studentCtx);
        when(enrollmentRepo.findAccessibleById(any(), any(), any(), eq(false), eq(true), eq(false), eq(true)))
                .thenReturn(Optional.empty());

        UUID foreignEnrollmentId = UUID.randomUUID();
        assertThatThrownBy(() -> service.list(foreignEnrollmentId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND);
        assertThatThrownBy(() -> service.leaveOptions(foreignEnrollmentId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND);
        verifyNoInteractions(bookingRepo);
    }

    @Test
    void bg05_leaveRequestScopesReadsAndAllowsAssignedCoachReview() {
        var repo = mock(LeaveRequestRepository.class);
        var mapper = mock(LeaveRequestMapper.class);
        var userRepo = mock(UserRepository.class);
        var contextResolver = mock(CurrentAccessContextResolver.class);
        var assignmentRepo = mock(CourseStaffAssignmentRepository.class);
        var service = new LeaveRequestService(
                repo, mapper, mock(PersonRepository.class), mock(ClassSessionRepository.class),
                mock(StudentEnrollmentRepository.class), mock(StudentSessionBookingRepository.class),
                mock(SessionAttendanceRepository.class), userRepo, contextResolver, mock(NotificationEngine.class));
        ReflectionTestUtils.setField(service, "courseStaffAssignmentRepository", assignmentRepo);

        UUID userId = UUID.randomUUID();
        UUID coachPersonId = UUID.randomUUID();
        AccessContext coachCtx = new AccessContext(
                userId, UUID.randomUUID(), coachPersonId, null,
                Set.of("COACH"), Set.of("LEAVE_REQUEST_READ", "LEAVE_REQUEST_REVIEW"));
        when(contextResolver.current()).thenReturn(coachCtx);
        when(repo.findAllDetailedByStatusAndScope(any(), eq(userId), eq(coachPersonId), eq(false), any()))
                .thenReturn(Page.empty());
        when(repo.countByStatusAndScope(LeaveRequestStatus.PENDING, userId, coachPersonId, false))
                .thenReturn(2L);

        service.list(LeaveRequestStatus.PENDING, PageRequest.of(0, 10));
        verify(repo).findAllDetailedByStatusAndScope(any(), eq(userId), eq(coachPersonId), eq(false), any());
        assertThat(service.getPendingCount().pendingCount()).isEqualTo(2L);

        UUID courseId = UUID.randomUUID();
        LocalDate sessionDate = LocalDate.of(2026, 12, 25);
        LeaveRequest lr = new LeaveRequest();
        lr.setLeaveRequestId(UUID.randomUUID());
        lr.setStatus(LeaveRequestStatus.PENDING);
        lr.setClassSession(ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(Course.builder().courseId(courseId).build())
                .sessionDate(sessionDate)
                .build());
        when(repo.findByIdForUpdate(lr.getLeaveRequestId())).thenReturn(Optional.of(lr));
        when(assignmentRepo.findEffectiveAssignmentsForStaffCourseOnDate(coachPersonId, courseId, sessionDate))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.reject(lr.getLeaveRequestId(), "no"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);

        CourseStaffAssignment activeAssignment = CourseStaffAssignment.builder()
                .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE)
                .build();
        when(assignmentRepo.findEffectiveAssignmentsForStaffCourseOnDate(coachPersonId, courseId, sessionDate))
                .thenReturn(List.of(activeAssignment));
        when(userRepo.findById(userId)).thenReturn(Optional.of(User.builder().userId(userId).build()));
        try (MockedStatic<SecurityUtil> sec = org.mockito.Mockito.mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getCurrentUserId).thenReturn(Optional.of(userId));
            service.reject(lr.getLeaveRequestId(), "ok");
        }
        assertThat(lr.getStatus()).isEqualTo(LeaveRequestStatus.REJECTED);
    }

    @Test
    void bg07_analyticsControllerRequiresAnalyticsRead() {
        PreAuthorize annotation = AnalyticsController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).contains(PermissionDefinition.ANALYTICS_READ.name(), ".getCode()");
    }

    @Test
    void bg08_rolePermissionServiceBlocksSystemAdminForNonPlatformOwner() {
        var platformOwnerService = mock(PlatformOwnerService.class);
        var service = new RolePermissionService(
                mock(RoleRepository.class), mock(PermissionRepository.class),
                mock(RolePermissionRepository.class), mock(RolePermissionMapper.class),
                platformOwnerService);
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(false);

        assertThatThrownBy(() -> service.replace("SYSTEM_ADMIN", Set.of("USER_READ")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
    }

    @Test
    void bg09_coachTimesheetCheckInEnforcesAccessPolicy() {
        var sessionRepo = mock(ClassSessionRepository.class);
        var assignmentRepo = mock(CourseStaffAssignmentRepository.class);
        var contextResolver = mock(CurrentAccessContextResolver.class);
        var policy = mock(CoachTimesheetAccessPolicy.class);
        var service = new CoachTimesheetService(
                mock(CoachTimesheetRepository.class), mock(CoachTimesheetMapper.class),
                assignmentRepo, sessionRepo, mock(PersonCodePolicy.class), contextResolver, policy);

        AccessContext coachCtx = new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of("COACH"), Set.of("COACH_TIMESHEET_CREATE"));
        ClassSession session = ClassSession.builder().classSessionId(UUID.randomUUID()).build();
        CourseStaffAssignment assignment = CourseStaffAssignment.builder().courseStaffAssignmentId(UUID.randomUUID()).build();
        when(contextResolver.current()).thenReturn(coachCtx);
        when(sessionRepo.findById(session.getClassSessionId())).thenReturn(Optional.of(session));
        when(assignmentRepo.findById(assignment.getCourseStaffAssignmentId())).thenReturn(Optional.of(assignment));
        doThrow(new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE))
                .when(policy).requireCanCreate(coachCtx, session, assignment);

        assertThatThrownBy(() -> service.checkIn(
                new CoachTimesheetDTO.CheckInRequest(session.getClassSessionId(), assignment.getCourseStaffAssignmentId())))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);
    }

    @Test
    void bg10_sparringRegistriesIsolateRoomsByTenant() {
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        SparringRoomRegistry roomRegistry = new SparringRoomRegistry(60_000);
        try {
            var created = roomRegistry.create(tenantA);
            assertThat(roomRegistry.get(created.roomCode(), tenantA).roomCode()).isEqualTo(created.roomCode());
            assertThatThrownBy(() -> roomRegistry.get(created.roomCode(), tenantB))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getErrorCode())
                    .isEqualTo(SparringErrorCode.ROOM_NOT_FOUND);
        } finally {
            ReflectionTestUtils.invokeMethod(roomRegistry, "shutdown");
        }

        SparringPracticeRoomRegistry practiceRegistry = new SparringPracticeRoomRegistry(500);
        try {
            var created = practiceRegistry.create(new SparringPracticeCreateRequest(3, 2), tenantA);
            assertThat(practiceRegistry.get(created.roomCode(), tenantA).roomCode()).isEqualTo(created.roomCode());
            assertThatThrownBy(() -> practiceRegistry.get(created.roomCode(), tenantB))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getErrorCode())
                    .isEqualTo(SparringErrorCode.ROOM_NOT_FOUND);
        } finally {
            ReflectionTestUtils.invokeMethod(practiceRegistry, "shutdown");
        }
    }

    @Test
    void phase1_authenticationMapperPopulatesPlatformOwner() {
        AuthenticationMapper mapper = new AuthenticationMapper() {};
        AuthorizationSnapshot snapshot = new AuthorizationSnapshot(
                UUID.randomUUID(), "0900000000", UserStatus.ACTIVE,
                1L, UUID.randomUUID(), Set.of("SYSTEM_ADMIN"), java.util.Map.of(), Set.of("TENANT_READ"));
        LoginRes ownerRes = mapper.toResponse("tok", "dev", snapshot, null, List.of(), null, List.of(), true);
        LoginRes normalRes = mapper.toResponse("tok", "dev", snapshot, null, List.of(), null, List.of(), false);
        assertThat(ownerRes.getUser().platformOwner()).isTrue();
        assertThat(normalRes.getUser().platformOwner()).isFalse();
    }
}
