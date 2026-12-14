package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.ClassSessionScheduleSnapshot;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.BookingSource;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.LeaveRequestMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.command.LeaveRequestApprovedCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.command.LeaveRequestRejectedCommand;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LeaveRequestServiceTest {
    private LeaveRequestRepository repository;
    private PersonRepository personRepository;
    private ClassSessionRepository classSessionRepository;
    private StudentEnrollmentRepository enrollmentRepository;
    private StudentSessionBookingRepository bookingRepository;
    private SessionAttendanceRepository attendanceRepository;
    private UserRepository userRepository;
    private CurrentAccessContextResolver accessContextResolver;
    private NotificationEngine notificationEngine;
    private LeaveRequestService service;

    private UUID userId;
    private UUID personId;
    private Course course;
    private StudentEnrollment enrollment;
    private ClassSession leaveSession;

    @BeforeEach
    void setUp() {
        repository = mock(LeaveRequestRepository.class);
        personRepository = mock(PersonRepository.class);
        classSessionRepository = mock(ClassSessionRepository.class);
        enrollmentRepository = mock(StudentEnrollmentRepository.class);
        bookingRepository = mock(StudentSessionBookingRepository.class);
        attendanceRepository = mock(SessionAttendanceRepository.class);
        userRepository = mock(UserRepository.class);
        accessContextResolver = mock(CurrentAccessContextResolver.class);
        notificationEngine = mock(NotificationEngine.class);

        service = new LeaveRequestService(
                repository,
                mock(LeaveRequestMapper.class),
                personRepository,
                classSessionRepository,
                enrollmentRepository,
                bookingRepository,
                attendanceRepository,
                userRepository,
                accessContextResolver,
                notificationEngine
        );

        userId = UUID.randomUUID();
        personId = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "HS512").subject(userId.toString()).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, null, List.of()));
        when(userRepository.findById(userId)).thenReturn(Optional.of(User.builder().userId(userId).build()));
        when(accessContextResolver.current()).thenReturn(new AccessContext(
                userId, personId, null, null, Set.of("SYSTEM_ADMIN"), Set.of()));

        course = Course.builder().courseId(UUID.randomUUID()).name("Cơ bản - Phòng tập").capacity(20).build();
        TrainingPlan plan = TrainingPlan.builder().course(course).durationMonths(3).build();
        CoursePurchase purchase = CoursePurchase.builder().trainingPlan(plan).build();
        enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(UUID.randomUUID())
                .studentPerson(Person.builder().personId(personId).build())
                .coursePurchase(purchase)
                .startDate(LocalDate.now().minusDays(10))
                .endDate(LocalDate.now().plusDays(60))
                .status(StudentEnrollmentStatus.ACTIVE)
                .build();

        CourseSchedule leaveSchedule = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build();
        leaveSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(leaveSchedule)
                .sessionDate(LocalDate.now().plusDays(2))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.STANDARD)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();

        when(personRepository.lockForParticipation(personId)).thenReturn(Optional.of(Person.builder().personId(personId).build()));
        when(personRepository.findById(personId)).thenReturn(Optional.of(Person.builder().personId(personId).build()));
        when(classSessionRepository.findDetailedById(leaveSession.getClassSessionId()))
                .thenReturn(Optional.of(leaveSession));
        when(enrollmentRepository.findDetailedForAttendanceByPersonAndCourseSchedule(
                personId, leaveSchedule.getCourseScheduleId(), leaveSession.getSessionDate()))
                .thenReturn(Optional.of(enrollment));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createRejectsWhenPastMidnightDeadline() {
        leaveSession.setSessionDate(LocalDate.now());
        var req = new LeaveRequestDTO.CreateRequest(
                personId, leaveSession.getClassSessionId(), LeaveRequestPurpose.MAKEUP,
                null, true, "Con bị ốm");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.LEAVE_REQUEST_DEADLINE_PASSED));
    }

    @Test
    void createWithoutMakeupRequiresAcceptForfeitTrue() {
        var req = new LeaveRequestDTO.CreateRequest(
                personId, leaveSession.getClassSessionId(), LeaveRequestPurpose.MAKEUP,
                null, false, "Con bị ốm");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.LEAVE_REQUEST_FORFEIT_CONFIRMATION_REQUIRED));
    }

    @Test
    void getMakeupOptionsFiltersOnlySameCourseStandardEligibleSessions() {
        Course otherCourse = Course.builder().courseId(UUID.randomUUID()).name("Nâng cao").capacity(20).build();
        ClassSession validStandard = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(4))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.STANDARD)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();
        ClassSession requiredSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(5))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.REQUIRED)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();
        ClassSession otherCourseSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(otherCourse)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(6))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.STANDARD)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();

        when(classSessionRepository.findFutureBookableCandidates(any(), any()))
                .thenReturn(List.of(validStandard, requiredSession, otherCourseSession));
        when(bookingRepository.findReservedByPersonId(personId)).thenReturn(List.of());
        when(bookingRepository.countBySessionIds(any())).thenReturn(List.of());

        var result = service.getMakeupOptions(personId, leaveSession.getClassSessionId());

        assertThat(result.leaveSessionType()).isEqualTo(SessionType.STANDARD);
        assertThat(result.options()).hasSize(1);
        assertThat(result.options().get(0).classSessionId()).isEqualTo(validStandard.getClassSessionId());
    }

    @Test
    void getMakeupOptionsAllowsRequiredAndStandardWhenLeaveSessionIsRequired() {
        ClassSession requiredLeaveSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(leaveSession.getCourseSchedule())
                .sessionDate(LocalDate.now().plusDays(2))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.REQUIRED)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();
        ClassSession validStandard = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(4))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.STANDARD)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();
        ClassSession validRequired = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(5))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.REQUIRED)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();

        when(classSessionRepository.findDetailedById(requiredLeaveSession.getClassSessionId()))
                .thenReturn(Optional.of(requiredLeaveSession));
        when(enrollmentRepository.findDetailedForAttendanceByPersonAndCourseSchedule(
                personId, requiredLeaveSession.getCourseSchedule().getCourseScheduleId(), requiredLeaveSession.getSessionDate()))
                .thenReturn(Optional.of(enrollment));
        when(classSessionRepository.findFutureBookableCandidates(any(), any()))
                .thenReturn(List.of(validStandard, validRequired));
        when(bookingRepository.findReservedByPersonId(personId)).thenReturn(List.of());
        when(bookingRepository.countBySessionIds(any())).thenReturn(List.of());

        var result = service.getMakeupOptions(personId, requiredLeaveSession.getClassSessionId());

        assertThat(result.leaveSessionType()).isEqualTo(SessionType.REQUIRED);
        assertThat(result.options()).hasSize(2);
    }

    @Test
    void approveWithMakeupCreatesMakeupBookingAndExcusedAttendance() {
        ClassSession makeupSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(4))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder()
                        .sessionType(SessionType.STANDARD)
                        .location(BranchLocation.INDOOR)
                        .build())
                .build();
        StudentSessionBooking sourceBooking = StudentSessionBooking.builder()
                .studentSessionBookingId(UUID.randomUUID())
                .enrollment(enrollment)
                .classSession(leaveSession)
                .source(BookingSource.RECURRING)
                .status(BookingStatus.RESERVED)
                .build();

        LeaveRequest request = new LeaveRequest();
        request.setLeaveRequestId(UUID.randomUUID());
        request.setPerson(Person.builder().personId(personId).build());
        request.setClassSession(leaveSession);
        request.setMakeupClassSession(makeupSession);
        request.setStudentEnrollment(enrollment);
        request.setStatus(LeaveRequestStatus.PENDING);

        when(repository.findByIdForUpdate(request.getLeaveRequestId())).thenReturn(Optional.of(request));

        when(bookingRepository.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(), leaveSession.getClassSessionId()))
                .thenReturn(Optional.of(sourceBooking));
        when(bookingRepository.findReservedByPersonId(personId)).thenReturn(List.of());
        when(bookingRepository.countByClassSession_ClassSessionIdAndStatusNot(
                makeupSession.getClassSessionId(), BookingStatus.CANCELLED)).thenReturn(0L);

        service.approve(request.getLeaveRequestId(), "Đồng ý");

        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.APPROVED);
        assertThat(sourceBooking.getStatus()).isEqualTo(BookingStatus.CANCELLED);

        ArgumentCaptor<StudentSessionBooking> bookingCaptor = ArgumentCaptor.forClass(StudentSessionBooking.class);
        verify(bookingRepository).save(bookingCaptor.capture());
        assertThat(bookingCaptor.getValue().getSource()).isEqualTo(BookingSource.MAKEUP);
        assertThat(bookingCaptor.getValue().getClassSession()).isEqualTo(makeupSession);

        ArgumentCaptor<SessionAttendance> attendanceCaptor = ArgumentCaptor.forClass(SessionAttendance.class);
        verify(attendanceRepository).save(attendanceCaptor.capture());
        assertThat(attendanceCaptor.getValue().getAttendanceStatus()).isEqualTo(AttendanceStatus.EXCUSED);
    }

    @Test
    void approveWithForfeitSettlesSourceBookingAndRecordsExcused() {
        StudentSessionBooking sourceBooking = StudentSessionBooking.builder()
                .studentSessionBookingId(UUID.randomUUID())
                .enrollment(enrollment)
                .classSession(leaveSession)
                .source(BookingSource.RECURRING)
                .status(BookingStatus.RESERVED)
                .build();

        LeaveRequest request = new LeaveRequest();
        request.setLeaveRequestId(UUID.randomUUID());
        request.setPerson(Person.builder().personId(personId).build());
        request.setClassSession(leaveSession);
        request.setStudentEnrollment(enrollment);
        request.setAcceptForfeit(true);
        request.setStatus(LeaveRequestStatus.PENDING);

        when(repository.findByIdForUpdate(request.getLeaveRequestId())).thenReturn(Optional.of(request));
        when(bookingRepository.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(), leaveSession.getClassSessionId()))
                .thenReturn(Optional.of(sourceBooking));

        service.approve(request.getLeaveRequestId(), null);

        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.APPROVED);
        assertThat(sourceBooking.getStatus()).isEqualTo(BookingStatus.SETTLED);
        verify(bookingRepository, never()).save(any());
        verify(attendanceRepository).save(any(SessionAttendance.class));
        verify(notificationEngine).publish(any(LeaveRequestApprovedCommand.class));
    }

    @Test
    void listPendingDefaultsToUrgencySortBySessionDateAndTime() {
        when(repository.findAllDetailedByStatus(eq(LeaveRequestStatus.PENDING), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.list(LeaveRequestStatus.PENDING, PageRequest.of(0, 20));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAllDetailedByStatus(eq(LeaveRequestStatus.PENDING), pageableCaptor.capture());
        Sort sort = pageableCaptor.getValue().getSort();
        assertThat(sort.getOrderFor("createdAt")).isNotNull();
        assertThat(sort.getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);

    }

    @Test
    void listApprovedDefaultsToReviewedAtDescSort() {
        when(repository.findAllDetailedByStatus(eq(LeaveRequestStatus.APPROVED), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.list(LeaveRequestStatus.APPROVED, PageRequest.of(0, 20));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAllDetailedByStatus(eq(LeaveRequestStatus.APPROVED), pageableCaptor.capture());
        Sort sort = pageableCaptor.getValue().getSort();
        assertThat(sort.getOrderFor("reviewedAt")).isNotNull();
        assertThat(sort.getOrderFor("reviewedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void getPendingCountDelegatesToRepository() {
        when(repository.countByStatus(LeaveRequestStatus.PENDING)).thenReturn(3L);

        var result = service.getPendingCount();

        assertThat(result.pendingCount()).isEqualTo(3L);
    }

    @Test
    void approveSucceedsEvenWhenSessionIsToday() {
        leaveSession.setSessionDate(LocalDate.now());
        StudentSessionBooking sourceBooking = StudentSessionBooking.builder()
                .studentSessionBookingId(UUID.randomUUID())
                .enrollment(enrollment)
                .classSession(leaveSession)
                .source(BookingSource.RECURRING)
                .status(BookingStatus.RESERVED)
                .build();

        LeaveRequest request = new LeaveRequest();
        request.setLeaveRequestId(UUID.randomUUID());
        request.setPerson(Person.builder().personId(personId).build());
        request.setClassSession(leaveSession);
        request.setStudentEnrollment(enrollment);
        request.setAcceptForfeit(true);
        request.setStatus(LeaveRequestStatus.PENDING);

        when(repository.findByIdForUpdate(request.getLeaveRequestId())).thenReturn(Optional.of(request));
        when(bookingRepository.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(), leaveSession.getClassSessionId()))
                .thenReturn(Optional.of(sourceBooking));

        service.approve(request.getLeaveRequestId(), null);

        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.APPROVED);
        verify(notificationEngine).publish(any(LeaveRequestApprovedCommand.class));
    }

    private LeaveRequest pendingForfeit() {
        LeaveRequest request = new LeaveRequest();
        request.setLeaveRequestId(UUID.randomUUID());
        request.setPerson(Person.builder().personId(personId).build());
        request.setClassSession(leaveSession);
        request.setStudentEnrollment(enrollment);
        request.setAcceptForfeit(true);
        request.setStatus(LeaveRequestStatus.PENDING);
        when(repository.findByIdForUpdate(request.getLeaveRequestId())).thenReturn(Optional.of(request));
        return request;
    }

    private ClassSession makeupSession(int days) {
        return ClassSession.builder().classSessionId(UUID.randomUUID()).course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.now().plusDays(days)).startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 30))
                .status(SessionStatus.SCHEDULED).scheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.STANDARD).build()).build();
    }

    @Test void makeupCanBeBeforeLeaveWhenBothAreInTheFuture() {
        var request = pendingForfeit();
        request.setMakeupClassSession(makeupSession(1));
        service.approve(request.getLeaveRequestId(), null);
        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.APPROVED);
    }

    @Test void capacityIncludesRecurringStudentsWhoseBookingsAreNotMaterializedYet() {
        var request = pendingForfeit();
        var target = makeupSession(1); request.setMakeupClassSession(target);
        when(bookingRepository.countUnmaterializedRecurringParticipants(target.getClassSessionId())).thenReturn(20L);
        assertThatThrownBy(() -> service.approve(request.getLeaveRequestId(), null)).isInstanceOf(ApiException.class);
        verify(bookingRepository, never()).save(any()); verifyNoInteractions(notificationEngine);
    }

    @Test void unmaterializedRecurringScheduleConflictRejectsApproval() {
        var request = pendingForfeit(); request.setMakeupClassSession(makeupSession(1));
        when(classSessionRepository.existsPersonalScheduleOverlap(any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertThatThrownBy(() -> service.approve(request.getLeaveRequestId(), null)).isInstanceOf(ApiException.class);
        verify(bookingRepository, never()).save(any());
    }

    @Test void participationQueriesUseWriteLocksAndDeterministicSessionOrder() throws Exception {
        assertThat(PersonRepository.class.getMethod("lockForParticipation", UUID.class)
                .getAnnotation(org.springframework.data.jpa.repository.Lock.class).value()).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        var method = ClassSessionRepository.class.getMethod("lockParticipationSessions", java.util.Collection.class);
        assertThat(method.getAnnotation(org.springframework.data.jpa.repository.Lock.class).value()).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(method.getAnnotation(org.springframework.data.jpa.repository.Query.class).value()).contains("order by c.classSessionId");
        var requestLock = LeaveRequestRepository.class.getMethod("findByIdForUpdate", UUID.class);
        assertThat(requestLock.getAnnotation(org.springframework.data.jpa.repository.Lock.class).value()).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(requestLock.getAnnotation(org.springframework.data.jpa.repository.Query.class).value()).doesNotContain("join fetch");
    }

    @Test void approvalLocksRequestThenPersonThenSessions() {
        var request = pendingForfeit();
        service.approve(request.getLeaveRequestId(), null);
        var order = inOrder(repository, personRepository, classSessionRepository, bookingRepository);
        order.verify(repository).findByIdForUpdate(request.getLeaveRequestId());
        order.verify(personRepository).lockForParticipation(personId);
        order.verify(classSessionRepository).lockParticipationSessions(List.of(leaveSession.getClassSessionId()));
        order.verify(bookingRepository).findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(), leaveSession.getClassSessionId());
    }

    @Test void retryAfterApprovalCannotWriteOrNotifyTwice() {
        var request = pendingForfeit();
        service.approve(request.getLeaveRequestId(), null);
        assertThatThrownBy(() -> service.approve(request.getLeaveRequestId(), null))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.LEAVE_REQUEST_ALREADY_PROCESSED));
        verify(notificationEngine, times(1)).publish(any(LeaveRequestApprovedCommand.class));
        verify(attendanceRepository, times(1)).save(any());
    }

    @Test void anotherRequestCannotReuseCancelledSourceBooking() {
        var request = pendingForfeit();
        when(bookingRepository.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(), leaveSession.getClassSessionId())).thenReturn(Optional.of(
                StudentSessionBooking.builder().status(BookingStatus.CANCELLED).build()));
        assertThatThrownBy(() -> service.approve(request.getLeaveRequestId(), null)).isInstanceOf(ApiException.class);
        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.PENDING);
        verify(bookingRepository, never()).save(any()); verifyNoInteractions(notificationEngine);
    }

    @Test void existingRealAttendanceBlocksApprovalWithoutSideEffects() {
        var request = pendingForfeit();
        when(attendanceRepository.existsByClassSession_ClassSessionIdAndPerson_PersonIdAndAttendanceStatusNot(
                leaveSession.getClassSessionId(), personId, AttendanceStatus.EXCUSED)).thenReturn(true);
        assertThatThrownBy(() -> service.approve(request.getLeaveRequestId(), null)).isInstanceOf(ApiException.class);
        verify(bookingRepository, never()).save(any()); verifyNoInteractions(notificationEngine);
    }

    @Test
    void rejectNotifiesGuardianAndDoesNotMutateBookings() {
        LeaveRequest request = new LeaveRequest();
        request.setLeaveRequestId(UUID.randomUUID());
        request.setPerson(Person.builder().personId(personId).build());
        request.setClassSession(leaveSession);
        request.setStudentEnrollment(enrollment);
        request.setStatus(LeaveRequestStatus.PENDING);

        when(repository.findByIdForUpdate(request.getLeaveRequestId())).thenReturn(Optional.of(request));

        service.reject(request.getLeaveRequestId(), "Lịch tập bù đã đủ sĩ số");

        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.REJECTED);
        assertThat(request.getReviewNote()).isEqualTo("Lịch tập bù đã đủ sĩ số");
        verify(bookingRepository, never()).save(any());
        verify(notificationEngine).publish(any(LeaveRequestRejectedCommand.class));
    }
}
