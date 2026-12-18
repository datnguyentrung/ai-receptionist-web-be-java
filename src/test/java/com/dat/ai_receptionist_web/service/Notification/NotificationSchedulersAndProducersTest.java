package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.domain.Finance.Wallet;
import com.dat.ai_receptionist_web.domain.Finance.WalletTopUpRequest;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget;
import com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus;
import com.dat.ai_receptionist_web.enums.Finance.WalletTopUpRequestStatus;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetScope;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTopUpRequestRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingSocialAccountRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingTargetRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationReminderStateRepository;
import com.dat.ai_receptionist_web.repository.Training.*;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import com.dat.ai_receptionist_web.service.Crm.CrmNotificationScheduler;
import com.dat.ai_receptionist_web.service.Finance.FinanceNotificationScheduler;
import com.dat.ai_receptionist_web.service.Marketing.MarketingAndCoreNotificationScheduler;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRegistry;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplateRenderer;
import com.dat.ai_receptionist_web.service.Notification.engine.YamlNotificationTemplateLoader;
import com.dat.ai_receptionist_web.service.Training.EnrollmentQuotaService;
import com.dat.ai_receptionist_web.service.Training.scheduling.TrainingNotificationScheduler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationSchedulersAndProducersTest {

    private static final UUID TENANT_ID = UUID.randomUUID();
    private static final Clock FIXED_CLOCK = Clock.fixed(
            LocalDateTime.of(2026, 6, 15, 8, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(),
            ZoneId.of("Asia/Ho_Chi_Minh"));

    @Mock private NotificationEngine notificationEngine;
    @Mock private NotificationPolicyService policyService;
    @Mock private NotificationReminderStateRepository reminderStateRepository;

    private NotificationScheduleCoordinator coordinator;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_ID);
        coordinator = new NotificationScheduleCoordinator(
                notificationEngine, policyService, reminderStateRepository, new ObjectMapper(), FIXED_CLOCK);
        lenient().when(policyService.isTenantEnabled(any(), any())).thenReturn(true);
        lenient().when(reminderStateRepository.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), any()))
                .thenReturn(Optional.empty());
        lenient().when(reminderStateRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void trainingScheduler_firesSessionStartingSoonAndRendersMissingCoachReminder() {
        TenantJobRunner runner = mock(TenantJobRunner.class);
        ClassSessionRepository sessionRepo = mock(ClassSessionRepository.class);
        StudentSessionBookingRepository bookingRepo = mock(StudentSessionBookingRepository.class);
        SessionAttendanceRepository attRepo = mock(SessionAttendanceRepository.class);
        LeaveRequestRepository leaveRepo = mock(LeaveRequestRepository.class);
        CourseStaffAssignmentRepository assignRepo = mock(CourseStaffAssignmentRepository.class);
        CoachTimesheetRepository tsRepo = mock(CoachTimesheetRepository.class);
        StudentEnrollmentRepository enrollRepo = mock(StudentEnrollmentRepository.class);
        EnrollmentScheduleChangeRequestRepository scRepo = mock(EnrollmentScheduleChangeRequestRepository.class);
        BeltExamRepository beltRepo = mock(BeltExamRepository.class);
        EnrollmentQuotaService quotaService = mock(EnrollmentQuotaService.class);

        TrainingNotificationScheduler scheduler = new TrainingNotificationScheduler(
                runner, coordinator, sessionRepo, bookingRepo, attRepo, leaveRepo,
                assignRepo, tsRepo, enrollRepo, scRepo, beltRepo, quotaService);

        UUID personId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Course course = Course.builder().courseId(UUID.randomUUID()).name("Taekwondo Căn Bản").build();
        ClassSession session = ClassSession.builder()
                .classSessionId(sessionId)
                .course(course)
                .sessionDate(LocalDate.of(2026, 6, 15))
                .startTime(LocalTime.of(8, 30))
                .endTime(LocalTime.of(10, 0))
                .status(SessionStatus.SCHEDULED)
                .build();

        ClassSession sessionWithoutCoach = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(course)
                .courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).build())
                .sessionDate(LocalDate.of(2026, 6, 15))
                .startTime(LocalTime.of(7, 50))
                .endTime(LocalTime.of(9, 0))
                .status(SessionStatus.SCHEDULED)
                .build();

        when(sessionRepo.findSessionsBetweenDatesAndStatuses(eq(TENANT_ID), any(), any(), any()))
                .thenReturn(List.of(session, sessionWithoutCoach));
        when(bookingRepo.findReservedMakeupBookingsBySessionId(sessionId)).thenReturn(List.of());
        when(bookingRepo.findReservedPersonIdsBySessionId(sessionId)).thenReturn(Set.of(personId));
        when(leaveRepo.findByClassSessionIds(any())).thenReturn(List.of());

        doAnswer(inv -> {
            ((java.util.function.Consumer<UUID>) inv.getArgument(1)).accept(TENANT_ID);
            return null;
        }).when(runner).runForAllActiveTenants(any(), any());

        scheduler.runFiveMinuteReminders();

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationEngine, atLeastOnce()).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(NotificationCommand::eventCode)
                .contains(NotificationEventCode.CLASS_SESSION_STARTING_SOON);
        assertThat(captor.getAllValues().stream()
                .filter(command -> command.eventCode() == NotificationEventCode.CLASS_SESSION_COACH_MISSING)
                .toList()).singleElement().satisfies(command -> {
                    NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
                    YamlNotificationTemplateLoader loader =
                            new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer);
                    NotificationRegistry registry = new NotificationRegistry(loader.loadDefaultTemplates());
                    assertThat(command.variant()).isEqualTo("NO_ASSIGNMENT");
                    var template = registry.get(command.eventCode(), command.variant());
                    assertThat(renderer.render(template, command.variables()).body())
                            .contains("Taekwondo Căn Bản lúc 07:50");
                });
    }

    @Test
    void financeScheduler_firesTopUpOverdueAndInsufficientBalance() {
        TenantJobRunner runner = mock(TenantJobRunner.class);
        WalletTopUpRequestRepository topUpRepo = mock(WalletTopUpRequestRepository.class);
        StudentEnrollmentRepository enrollRepo = mock(StudentEnrollmentRepository.class);
        WalletRepository walletRepo = mock(WalletRepository.class);
        FinanceNotificationScheduler scheduler = new FinanceNotificationScheduler(
                runner, coordinator, topUpRepo, enrollRepo, walletRepo);

        UUID personId = UUID.randomUUID();
        Person student = Person.builder().personId(personId).fullName("Nguyễn Văn A").build();
        Wallet wallet = Wallet.builder().walletId(UUID.randomUUID()).person(student).balance(new BigDecimal("100000")).build();
        WalletTopUpRequest req = WalletTopUpRequest.builder()
                .topUpRequestId(UUID.randomUUID())
                .wallet(wallet)
                .amount(new BigDecimal("500000"))
                .status(WalletTopUpRequestStatus.PENDING)
                .build();

        when(topUpRepo.findByTenantIdAndStatusAndCreatedAtBefore(eq(TENANT_ID), eq(WalletTopUpRequestStatus.PENDING), any()))
                .thenReturn(List.of(req));

        TrainingPlan plan = TrainingPlan.builder()
                .trainingPlanId(UUID.randomUUID())
                .course(Course.builder().courseId(UUID.randomUUID()).name("Gói 3 Tháng").build())
                .finalPrice(new BigDecimal("1500000"))
                .build();
        CoursePurchase purchase = CoursePurchase.builder().coursePurchaseId(UUID.randomUUID()).trainingPlan(plan).build();
        StudentEnrollment activeEnrollment = StudentEnrollment.builder()
                .studentEnrollmentId(UUID.randomUUID())
                .studentPerson(student)
                .coursePurchase(purchase)
                .endDate(LocalDate.of(2026, 6, 18))
                .status(StudentEnrollmentStatus.ACTIVE)
                .build();

        when(enrollRepo.findByTenantIdAndStatus(TENANT_ID, StudentEnrollmentStatus.PENDING_START)).thenReturn(List.of());
        when(enrollRepo.findRenewalCandidates(TENANT_ID, LocalDate.of(2026, 6, 15), LocalDate.of(2026, 6, 22)))
                .thenReturn(List.of(activeEnrollment));
        when(walletRepo.findByPerson_PersonIdIn(Set.of(personId))).thenReturn(List.of(wallet));

        doAnswer(inv -> {
            ((java.util.function.Consumer<UUID>) inv.getArgument(1)).accept(TENANT_ID);
            return null;
        }).when(runner).runForAllActiveTenants(any(), any());

        scheduler.runTopUpOverdueChecks();
        scheduler.runRenewalWalletChecks();

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationEngine, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(NotificationCommand::eventCode)
                .containsExactlyInAnyOrder(
                        NotificationEventCode.WALLET_TOP_UP_REVIEW_OVERDUE,
                        NotificationEventCode.WALLET_INSUFFICIENT_FOR_RENEWAL);
    }

    @Test
    void crmScheduler_firesFirstContactOverdueAndTrialStartingSoon() {
        TenantJobRunner runner = mock(TenantJobRunner.class);
        LeadRepository leadRepo = mock(LeadRepository.class);
        TrialRegistrationRepository trialRepo = mock(TrialRegistrationRepository.class);
        CrmNotificationScheduler scheduler = new CrmNotificationScheduler(runner, coordinator, leadRepo, trialRepo);

        User assignee = User.builder().userId(UUID.randomUUID()).build();
        Lead lead = Lead.builder()
                .leadId(UUID.randomUUID())
                .assignedUser(assignee)
                .status(LeadStatus.NEW)
                .createdAt(LocalDateTime.of(2026, 6, 15, 7, 0))
                .build();
        when(leadRepo.findByTenantIdAndStatusAndLastContactedAtIsNullAndCreatedAtBefore(eq(TENANT_ID), eq(LeadStatus.NEW), any()))
                .thenReturn(List.of(lead));
        when(leadRepo.findByTenantIdAndStatusInAndNextFollowUpAtIsNotNull(eq(TENANT_ID), any())).thenReturn(List.of());

        Person coach = Person.builder().personId(UUID.randomUUID()).fullName("HLV Hùng").build();
        ClassSession trialSession = ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .course(Course.builder().courseId(UUID.randomUUID()).name("Lớp Kid").build())
                .sessionDate(LocalDate.of(2026, 6, 15))
                .startTime(LocalTime.of(8, 20))
                .endTime(LocalTime.of(9, 30))
                .build();
        TrialRegistration trial = TrialRegistration.builder()
                .trialRegistrationId(UUID.randomUUID())
                .lead(lead)
                .coachPerson(coach)
                .classSession(trialSession)
                .status(TrialRegistrationStatus.BOOKED)
                .build();
        when(trialRepo.findByTenantIdAndStatusAndClassSession_SessionDate(TENANT_ID, TrialRegistrationStatus.BOOKED, LocalDate.of(2026, 6, 15)))
                .thenReturn(List.of(trial));
        when(trialRepo.findByTenantIdAndStatusAndCoachFeedbackIsNull(TENANT_ID, TrialRegistrationStatus.ATTENDED))
                .thenReturn(List.of());

        doAnswer(inv -> {
            ((java.util.function.Consumer<UUID>) inv.getArgument(1)).accept(TENANT_ID);
            return null;
        }).when(runner).runForAllActiveTenants(any(), any());

        scheduler.runCrmReminders();

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationEngine, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(NotificationCommand::eventCode)
                .containsExactlyInAnyOrder(
                        NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE,
                        NotificationEventCode.TRIAL_SESSION_STARTING_SOON);
    }

    @Test
    void marketingAndCoreScheduler_firesTargetAchievedTokenExpiringCapacityAndBirthday() {
        TenantJobRunner runner = mock(TenantJobRunner.class);
        MarketingTargetRepository targetRepo = mock(MarketingTargetRepository.class);
        MarketingAnalyticsRepository analyticsRepo = mock(MarketingAnalyticsRepository.class);
        MarketingSocialAccountRepository socialRepo = mock(MarketingSocialAccountRepository.class);
        CourseRepository courseRepo = mock(CourseRepository.class);
        StudentEnrollmentRepository enrollRepo = mock(StudentEnrollmentRepository.class);
        PersonRepository personRepo = mock(PersonRepository.class);

        MarketingAndCoreNotificationScheduler scheduler = new MarketingAndCoreNotificationScheduler(
                runner, coordinator, targetRepo, analyticsRepo, socialRepo, courseRepo, enrollRepo, personRepo);

        UUID targetId = UUID.randomUUID();
        MarketingTarget target = MarketingTarget.builder()
                .marketingTargetId(targetId)
                .scope(MarketingTargetScope.USER)
                .user(User.builder().userId(UUID.randomUUID()).build())
                .targetType(MarketingTargetType.LEAD_GENERATED)
                .periodType(MarketingTargetPeriod.MONTHLY)
                .periodStart(LocalDate.of(2026, 6, 1))
                .periodEnd(LocalDate.of(2026, 7, 1))
                .targetValue(10)
                .build();
        when(targetRepo.findByTenantId(TENANT_ID)).thenReturn(List.of(target));
        when(analyticsRepo.targetActuals(eq(TENANT_ID), any(), any())).thenReturn(Map.of(targetId, 12L));

        MarketingSocialAccount social = MarketingSocialAccount.builder()
                .marketingSocialAccountId(UUID.randomUUID())
                .displayName("Fanpage Văn Quán")
                .tokenExpiresAt(LocalDateTime.of(2026, 6, 16, 12, 0))
                .build();
        when(socialRepo.findByTenantIdAndActiveTrueAndTokenExpiresAtIsNotNull(TENANT_ID)).thenReturn(List.of(social));

        Course fullCourse = Course.builder()
                .courseId(UUID.randomUUID())
                .name("Lớp Nâng Cao")
                .status(CourseStatus.ACTIVE)
                .capacity(20)
                .build();
        when(courseRepo.findAllByTenantIdAndStatus(TENANT_ID, CourseStatus.ACTIVE)).thenReturn(List.of(fullCourse));
        var occupancy = mock(StudentEnrollmentRepository.CourseStudentCount.class);
        when(occupancy.getCourseId()).thenReturn(fullCourse.getCourseId());
        when(occupancy.getStudentCount()).thenReturn(19L);
        when(enrollRepo.countCurrentStudentsByCourseIds(List.of(fullCourse.getCourseId()), LocalDate.of(2026, 6, 15)))
                .thenReturn(List.of(occupancy));

        Person birthdayStudent = Person.builder()
                .personId(UUID.randomUUID())
                .fullName("Trần Minh B")
                .birthDate(LocalDate.of(2015, 6, 15))
                .status(PersonStatus.ACTIVE)
                .build();
        when(personRepo.findAllByTenantIdAndStatus(TENANT_ID, PersonStatus.ACTIVE)).thenReturn(List.of(birthdayStudent));

        doAnswer(inv -> {
            ((java.util.function.Consumer<UUID>) inv.getArgument(1)).accept(TENANT_ID);
            return null;
        }).when(runner).runForAllActiveTenants(any(), any());

        scheduler.runDailyNotifications();

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationEngine, times(4)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(NotificationCommand::eventCode)
                .containsExactlyInAnyOrder(
                        NotificationEventCode.MARKETING_TARGET_ACHIEVED,
                        NotificationEventCode.MARKETING_SOCIAL_TOKEN_EXPIRING,
                        NotificationEventCode.COURSE_CAPACITY_WARNING,
                        NotificationEventCode.STUDENT_BIRTHDAY);
    }
}
