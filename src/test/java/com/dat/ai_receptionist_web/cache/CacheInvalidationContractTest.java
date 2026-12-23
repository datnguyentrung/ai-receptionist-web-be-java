package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.dto.Training.SessionAttendanceDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.enums.Training.BookingSource;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.mapper.Training.SessionAttendanceMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Catalog.CourseScheduleService;
import com.dat.ai_receptionist_web.service.Catalog.CourseScheduleTypeChangeService;
import com.dat.ai_receptionist_web.service.Core.PersonAvatarUrlCacheService;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Core.PersonService;
import com.dat.ai_receptionist_web.service.Core.SupabaseStorageService;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.CourseScheduleLearningProgressService;
import com.dat.ai_receptionist_web.service.Training.CourseStaffAssignmentService;
import com.dat.ai_receptionist_web.service.Training.EnrollmentQuotaService;
import com.dat.ai_receptionist_web.service.Training.FaceCheckInService;
import com.dat.ai_receptionist_web.service.Training.LeaveRequestService;
import com.dat.ai_receptionist_web.service.Training.RecurringBookingMaterializer;
import com.dat.ai_receptionist_web.service.Training.SessionAttendanceService;
import com.dat.ai_receptionist_web.service.Training.StudentSessionBookingService;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.SessionAttendanceAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.dat.ai_receptionist_web.service.Training.command.AttendanceCommandService;
import com.dat.ai_receptionist_web.service.Training.session.ClassSessionLifecycleService;
import com.dat.ai_receptionist_web.service.Training.session.ClassSessionService;
import com.dat.ai_receptionist_web.client.PythonBackendClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheInvalidationContractTest {
    private static final UUID TENANT_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_ID);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("mutationContracts")
    void mutationBumpsExpectedDomains(String label, RunnableInvoker invoker, CacheDomain[] expectedDomains) {
        CacheInvalidator invalidator = mock(CacheInvalidator.class);
        invoker.invoke(invalidator);
        verify(invalidator, times(1)).bumpCurrentTenantEpochAfterCommit(expectedDomains);
    }

    static Stream<Arguments> mutationContracts() {
        return Stream.of(
                Arguments.of("PersonService.delete", (RunnableInvoker) CacheInvalidationContractTest::runPersonDelete,
                        new CacheDomain[]{
                                CacheDomain.PERSON,
                                CacheDomain.LEAD,
                                CacheDomain.ENROLLMENT,
                                CacheDomain.STAFF,
                                CacheDomain.SCHEDULE,
                                CacheDomain.SESSION,
                                CacheDomain.MARKETING
                        }),
                Arguments.of("PersonService.deleteFaceEmbedding", (RunnableInvoker) CacheInvalidationContractTest::runPersonDeleteFace,
                        new CacheDomain[]{CacheDomain.PERSON}),
                Arguments.of("CourseScheduleService.delete", (RunnableInvoker) CacheInvalidationContractTest::runCourseScheduleDelete,
                        new CacheDomain[]{
                                CacheDomain.SCHEDULE,
                                CacheDomain.SESSION,
                                CacheDomain.ENROLLMENT,
                                CacheDomain.STAFF
                        }),
                Arguments.of("ClassSessionService.reopenAttendance", (RunnableInvoker) CacheInvalidationContractTest::runClassSessionReopen,
                        new CacheDomain[]{CacheDomain.SESSION}),
                Arguments.of("ClassSessionLifecycleService.activateSessions", (RunnableInvoker) CacheInvalidationContractTest::runLifecycleActivate,
                        new CacheDomain[]{CacheDomain.SCHEDULE, CacheDomain.SESSION}),
                Arguments.of("StudentSessionBookingService.cancel", (RunnableInvoker) CacheInvalidationContractTest::runBookingCancel,
                        new CacheDomain[]{CacheDomain.ENROLLMENT, CacheDomain.SESSION}),
                Arguments.of("SessionAttendanceService.quickCheckIn(staff)", (RunnableInvoker) CacheInvalidationContractTest::runQuickCheckInStaff,
                        new CacheDomain[]{CacheDomain.SESSION, CacheDomain.ATTENDANCE})
        );
    }

    @Test
    void lifecycleCompleteSessionsBumpsOncePerBatchNotPerRow() {
        ClassSessionRepository sessionRepo = mock(ClassSessionRepository.class);
        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        CacheInvalidator invalidator = mock(CacheInvalidator.class);

        ClassSession s1 = ClassSession.builder().classSessionId(UUID.randomUUID()).sessionDate(LocalDate.now()).build();
        ClassSession s2 = ClassSession.builder().classSessionId(UUID.randomUUID()).sessionDate(LocalDate.now()).build();
        when(sessionRepo.findSessionsToComplete(any(), any())).thenReturn(List.of(s1, s2));
        when(txTemplate.execute(any())).thenReturn(true, true);

        ClassSessionLifecycleService service = new ClassSessionLifecycleService(
                sessionRepo, mock(StudentEnrollmentRepository.class), mock(SessionAttendanceRepository.class), txTemplate);
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);

        int completed = service.completeSessions();
        assertEquals(2, completed);
        verify(invalidator, times(1)).bumpCurrentTenantEpochAfterCommit(CacheDomain.SCHEDULE, CacheDomain.SESSION);
    }

    @Test
    void recurringBookingMaterializerBumpsOncePerBatch() {
        StudentEnrollmentScheduleRepository scheduleRepo = mock(StudentEnrollmentScheduleRepository.class);
        StudentSessionBookingRepository bookingRepo = mock(StudentSessionBookingRepository.class);
        ClassSessionRepository sessionRepo = mock(ClassSessionRepository.class);
        CacheInvalidator invalidator = mock(CacheInvalidator.class);

        UUID courseScheduleId = UUID.randomUUID();
        LocalDate date = LocalDate.now().plusDays(1);
        CourseSchedule cs = CourseSchedule.builder().courseScheduleId(courseScheduleId).build();
        ClassSession session = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .courseSchedule(cs)
                .sessionDate(date)
                .build();
        StudentEnrollment enrollment = StudentEnrollment.builder()
                .studentEnrollmentId(UUID.randomUUID())
                .startDate(date.minusDays(5))
                .endDate(date.plusDays(30))
                .status(StudentEnrollmentStatus.ACTIVE)
                .build();
        StudentEnrollmentSchedule link = StudentEnrollmentSchedule.builder()
                .studentEnrollment(enrollment)
                .courseSchedule(cs)
                .effectiveFrom(date.minusDays(5))
                .effectiveTo(date.plusDays(30))
                .build();

        when(scheduleRepo.findPotentiallyEffectiveByCourseScheduleIdsAndDateRange(any(), any(), any()))
                .thenReturn(List.of(link));
        when(bookingRepo.findEnrollmentSessionPairsByClassSessionIds(any())).thenReturn(List.of());

        RecurringBookingMaterializer materializer = new RecurringBookingMaterializer(
                scheduleRepo, bookingRepo, sessionRepo);
        ReflectionTestUtils.setField(materializer, "cacheInvalidator", invalidator);

        materializer.materialize(List.of(session));
        verify(invalidator, times(1)).bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    @Test
    void forbiddenServicesHaveNoCacheableAnnotations() {
        List<Class<?>> forbidden = List.of(
                SessionAttendanceService.class,
                EnrollmentQuotaService.class,
                FaceCheckInService.class,
                LeaveRequestService.class,
                com.dat.ai_receptionist_web.service.Finance.WalletCommandService.class,
                com.dat.ai_receptionist_web.service.Finance.CoursePurchaseService.class
        );
        for (Class<?> clazz : forbidden) {
            for (Method method : clazz.getDeclaredMethods()) {
                assertNull(method.getAnnotation(Cacheable.class),
                        clazz.getSimpleName() + "." + method.getName() + " must NEVER be @Cacheable");
            }
        }
    }

    private static void runPersonDelete(CacheInvalidator invalidator) {
        PersonRepository repo = mock(PersonRepository.class);
        UUID id = UUID.randomUUID();
        Person person = Person.builder().personId(id).status(PersonStatus.ACTIVE).build();
        when(repo.findById(id)).thenReturn(Optional.of(person));
        PersonService service = new PersonService(
                repo, mock(WalletRepository.class), mock(PersonMapper.class), mock(PersonCodePolicy.class),
                mock(PositionRepository.class), mock(PythonBackendClient.class), mock(SupabaseStorageService.class),
                mock(PersonAvatarUrlCacheService.class), mock(PersonFaceImageUrlResolver.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.delete(id);
    }

    private static void runPersonDeleteFace(CacheInvalidator invalidator) {
        PersonRepository repo = mock(PersonRepository.class);
        UUID id = UUID.randomUUID();
        Person person = Person.builder().personId(id).faceImagePath("old.png").build();
        when(repo.findById(id)).thenReturn(Optional.of(person));
        when(repo.saveAndFlush(any(Person.class))).thenAnswer(inv -> inv.getArgument(0));
        PersonService service = new PersonService(
                repo, mock(WalletRepository.class), mock(PersonMapper.class), mock(PersonCodePolicy.class),
                mock(PositionRepository.class), mock(PythonBackendClient.class), mock(SupabaseStorageService.class),
                mock(PersonAvatarUrlCacheService.class), mock(PersonFaceImageUrlResolver.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.deleteFaceEmbedding(id);
    }

    private static void runCourseScheduleDelete(CacheInvalidator invalidator) {
        CourseScheduleRepository repo = mock(CourseScheduleRepository.class);
        UUID id = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(id)
                .course(Course.builder().courseId(courseId).build())
                .branch(Branch.builder().branchId(1L).build())
                .weekday(Weekday.MONDAY)
                .status(ScheduleStatus.ACTIVE)
                .sessionType(SessionType.STANDARD)
                .build();
        when(repo.findDetailedById(id)).thenReturn(Optional.of(schedule));
        when(repo.existsBySuccessorScheduleId(id)).thenReturn(false);
        when(repo.countByCourse_CourseId(courseId)).thenReturn(2L);
        CourseScheduleService service = new CourseScheduleService(
                repo, mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                mock(CourseRepository.class), mock(BranchRepository.class), mock(CourseScheduleMapper.class),
                mock(CourseStaffAssignmentService.class), mock(ClassSessionRepository.class),
                mock(CourseStaffAssignmentRepository.class), mock(StudentEnrollmentScheduleRepository.class),
                mock(CourseScheduleLearningProgressService.class), mock(CourseScheduleTypeChangeService.class),
                mock(PersonFaceImageUrlResolver.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.delete(id);
    }

    private static void runClassSessionReopen(CacheInvalidator invalidator) {
        ClassSessionRepository repo = mock(ClassSessionRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        ClassSessionAccessPolicy accessPolicy = mock(ClassSessionAccessPolicy.class);
        UUID id = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        ClassSession session = ClassSession.builder()
                .classSessionId(id)
                .course(Course.builder().courseId(courseId).build())
                .sessionDate(LocalDate.now().plusDays(1))
                .status(SessionStatus.SCHEDULED)
                .build();
        AccessContext ctx = new AccessContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of(), Set.of());
        when(contextResolver.current()).thenReturn(ctx);
        when(accessPolicy.resolveWriteScope(ctx)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(repo.findAccessibleById(id, ctx.activePersonId(), true)).thenReturn(Optional.of(session));
        when(repo.save(any(ClassSession.class))).thenAnswer(inv -> inv.getArgument(0));
        ClassSessionService service = new ClassSessionService(
                repo, mock(ClassSessionMapper.class), mock(CourseRepository.class), contextResolver,
                accessPolicy, mock(CourseStaffAssignmentRepository.class), mock(SessionAttendanceRepository.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.reopenAttendance(id, new ClassSessionDTO.ReopenAttendanceRequest(LocalDate.now().plusDays(2).atStartOfDay()));
    }

    private static void runLifecycleActivate(CacheInvalidator invalidator) {
        ClassSessionRepository repo = mock(ClassSessionRepository.class);
        when(repo.activateScheduledSessions(any(), any())).thenReturn(3);
        ClassSessionLifecycleService service = new ClassSessionLifecycleService(
                repo, mock(StudentEnrollmentRepository.class), mock(SessionAttendanceRepository.class), mock(TransactionTemplate.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.activateSessions();
    }

    private static void runBookingCancel(CacheInvalidator invalidator) {
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        StudentSessionBookingRepository bookingRepo = mock(StudentSessionBookingRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        StudentEnrollmentAccessPolicy accessPolicy = mock(StudentEnrollmentAccessPolicy.class);

        UUID enrollmentId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        AccessContext ctx = new AccessContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of(), Set.of());
        when(contextResolver.current()).thenReturn(ctx);
        when(accessPolicy.resolveWriteScope(ctx)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        when(enrollmentRepo.findAccessibleById(any(), any(), any(), any(Boolean.class), any(Boolean.class), any(Boolean.class), any(Boolean.class)))
                .thenReturn(Optional.of(StudentEnrollment.builder().studentEnrollmentId(enrollmentId).build()));
        StudentSessionBooking booking = StudentSessionBooking.builder()
                .studentSessionBookingId(bookingId)
                .source(BookingSource.MAKEUP)
                .status(BookingStatus.RESERVED)
                .classSession(ClassSession.builder()
                        .sessionDate(LocalDate.now().plusDays(2))
                        .startTime(LocalTime.of(18, 0))
                        .build())
                .build();
        when(bookingRepo.findByStudentSessionBookingIdAndEnrollment_StudentEnrollmentId(bookingId, enrollmentId))
                .thenReturn(Optional.of(booking));

        StudentSessionBookingService service = new StudentSessionBookingService(
                enrollmentRepo, mock(ClassSessionRepository.class), bookingRepo, mock(EnrollmentQuotaService.class),
                contextResolver, accessPolicy);
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);
        service.cancel(enrollmentId, bookingId);
    }

    private static void runQuickCheckInStaff(CacheInvalidator invalidator) {
        SessionAttendanceRepository attendanceRepo = mock(SessionAttendanceRepository.class);
        ClassSessionRepository sessionRepo = mock(ClassSessionRepository.class);
        CourseStaffAssignmentRepository staffRepo = mock(CourseStaffAssignmentRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        SessionAttendanceMapper mapper = mock(SessionAttendanceMapper.class);

        UUID sessionId = UUID.randomUUID();
        UUID assignmentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID staffPersonId = UUID.randomUUID();
        LocalDate sessionDate = LocalDate.now();
        ClassSession session = ClassSession.builder()
                .classSessionId(sessionId)
                .course(Course.builder().courseId(courseId).build())
                .sessionDate(sessionDate)
                .startTime(LocalTime.of(18, 0))
                .status(SessionStatus.ACTIVE)
                .build();
        Person staffPerson = Person.builder().personId(staffPersonId).fullName("Coach").build();
        CourseStaffAssignment assignment = CourseStaffAssignment.builder()
                .courseStaffAssignmentId(assignmentId)
                .assignmentType(AssignmentType.ASSISTANT_COACH)
                .staffPerson(staffPerson)
                .build();
        AccessContext ctx = new AccessContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of("SYSTEM_ADMIN"), Set.of());

        when(contextResolver.current()).thenReturn(ctx);
        when(sessionRepo.findById(sessionId)).thenReturn(Optional.of(session));
        when(attendanceRepo.findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(sessionId, assignmentId))
                .thenReturn(Optional.empty());
        when(staffRepo.findDetailedForAttendanceById(assignmentId)).thenReturn(Optional.of(assignment));
        when(attendanceRepo.saveAndFlush(any(SessionAttendance.class))).thenAnswer(inv -> {
            SessionAttendance saved = inv.getArgument(0);
            saved.setSessionAttendanceId(UUID.randomUUID());
            return saved;
        });

        SessionAttendanceService service = new SessionAttendanceService(
                attendanceRepo,
                mapper,
                sessionRepo,
                mock(StudentEnrollmentRepository.class),
                mock(PersonRepository.class),
                staffRepo,
                mock(PersonCodePolicy.class),
                contextResolver,
                mock(SessionAttendanceAccessPolicy.class),
                mock(ClassSessionAccessPolicy.class),
                mock(AttendanceCommandService.class),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                mock(com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine.class)
        );
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);

        service.quickCheckIn(new SessionAttendanceDTO.QuickCheckInRequest(sessionId, null, assignmentId));
    }

    @FunctionalInterface
    interface RunnableInvoker {
        void invoke(CacheInvalidator invalidator);
    }
}
