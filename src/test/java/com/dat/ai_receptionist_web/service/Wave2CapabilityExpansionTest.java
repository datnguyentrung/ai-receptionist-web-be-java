package com.dat.ai_receptionist_web.service;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeam;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanDTO;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus;
import com.dat.ai_receptionist_web.enums.Core.Belt;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingContentStatus;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingContentType;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingSyncStatus;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.mapper.Catalog.TrainingPlanAddonMapper;
import com.dat.ai_receptionist_web.mapper.Catalog.TrainingPlanMapper;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentMapper;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTeamMapper;
import com.dat.ai_receptionist_web.mapper.Training.LeaveRequestMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanAddonRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.EnrollmentAddonPurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingContentContributorRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingContentRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingTeamMemberRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingTeamRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Catalog.CourseScheduleService;
import com.dat.ai_receptionist_web.service.Catalog.CourseService;
import com.dat.ai_receptionist_web.service.Catalog.TrainingPlanService;
import com.dat.ai_receptionist_web.service.Core.PersonAvatarUrlCacheService;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Core.PersonService;
import com.dat.ai_receptionist_web.service.Core.SupabaseStorageService;
import com.dat.ai_receptionist_web.service.Finance.WalletAccessPolicy;
import com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentContributorService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingSocialAccountService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingTeamService;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.LeaveRequestService;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseSessionPlanningService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Wave2CapabilityExpansionTest {

    @Test
    void courseGetEvaluatesCapabilitiesAndHasTrainingPlans() {
        TrainingPlanRepository trainingPlans = mock(TrainingPlanRepository.class);
        CourseRepository repo = mock(CourseRepository.class);
        CourseMapper mapper = mock(CourseMapper.class);
        CourseScheduleService scheduleService = mock(CourseScheduleService.class);
        StudentEnrollmentRepository enrollmentRepo = mock(StudentEnrollmentRepository.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);

        CourseService service = new CourseService(
                trainingPlans, repo, mapper, scheduleService,
                mock(CourseSessionPlanningService.class), enrollmentRepo, mock(ClassSessionRepository.class));
        ReflectionTestUtils.setField(service, "accessContextResolver", contextResolver);

        UUID courseId = UUID.randomUUID();
        Course course = Course.builder().courseId(courseId).name("Kids").status(CourseStatus.ACTIVE).build();
        CourseDTO.Response base = new CourseDTO.Response(
                courseId, List.of(), "Kids", ScheduleLevel.BASIC, 20, 5, CourseStatus.ACTIVE, null, null, null);
        when(repo.findById(courseId)).thenReturn(Optional.of(course));
        when(enrollmentRepo.countCurrentStudentsByCourseId(eq(courseId), any())).thenReturn(5L);
        when(mapper.toResponse(course, 5)).thenReturn(base);
        when(scheduleService.findResponsesByCourseId(courseId)).thenReturn(List.of());
        when(mapper.withSchedules(base, List.of())).thenReturn(base);
        when(trainingPlans.existsByCourse_CourseId(courseId)).thenReturn(true);
        when(contextResolver.current()).thenReturn(new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of("COACH"),
                Set.of("COURSE_UPDATE", "COURSE_DELETE", "CLASS_SESSION_CREATE", "COURSE_STAFF_ASSIGNMENT_UPDATE")));

        try (MockedStatic<SecurityUtil> sec = org.mockito.Mockito.mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getJwt).thenReturn(Optional.of(mock(Jwt.class)));
            CourseDTO.Response res = service.get(courseId);
            assertThat(res.hasTrainingPlans()).isTrue();
            assertThat(res.capabilities()).isEqualTo(
                    new CourseDTO.Capabilities(true, false, true, true, true));
        }
    }

    @Test
    void trainingPlanGetEvaluatesLockedCapabilitiesWithoutListNPlusOne() {
        TrainingPlanRepository plans = mock(TrainingPlanRepository.class);
        CoursePurchaseRepository purchases = mock(CoursePurchaseRepository.class);
        TrainingPlanMapper mapper = mock(TrainingPlanMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);

        TrainingPlanService service = new TrainingPlanService(
                plans, mock(CourseRepository.class), mock(TrainingPlanAddonRepository.class),
                purchases, mock(EnrollmentAddonPurchaseRepository.class),
                mock(StudentEnrollmentScheduleRepository.class), mock(StudentSessionBookingRepository.class),
                mapper, mock(TrainingPlanAddonMapper.class));
        ReflectionTestUtils.setField(service, "accessContextResolver", contextResolver);

        UUID planId = UUID.randomUUID();
        TrainingPlan entity = new TrainingPlan();
        entity.setTrainingPlanId(planId);
        TrainingPlanDTO.SimpleResponse base = new TrainingPlanDTO.SimpleResponse(
                planId, null, 2, 1, ScheduleLevel.BASIC, 3, 24,
                BigDecimal.TEN, BigDecimal.TEN, TrainingPlanStatus.ACTIVE);

        when(plans.findAllFiltered(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of(entity)));
        when(mapper.toSimpleResponse(entity)).thenReturn(base);
        service.list(null, null, null, PageRequest.of(0, 10));
        verify(purchases, never()).existsByTrainingPlan_TrainingPlanId(any());

        when(plans.findById(planId)).thenReturn(Optional.of(entity));
        when(purchases.existsByTrainingPlan_TrainingPlanId(planId)).thenReturn(true);
        when(contextResolver.current()).thenReturn(new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, Set.of("STAFF"),
                Set.of("TRAINING_PLAN_UPDATE", "TRAINING_PLAN_DELETE")));

        try (MockedStatic<SecurityUtil> sec = org.mockito.Mockito.mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getJwt).thenReturn(Optional.of(mock(Jwt.class)));
            TrainingPlanDTO.SimpleResponse res = service.get(planId);
            assertThat(res.configurationLocked()).isTrue();
            assertThat(res.capabilities()).isEqualTo(new TrainingPlanDTO.Capabilities(true, false, false));
        }
    }

    @Test
    void leaveRequestComputesCapabilitiesInMemoryWithoutExtraQueries() {
        LeaveRequestRepository repo = mock(LeaveRequestRepository.class);
        LeaveRequestMapper mapper = mock(LeaveRequestMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);

        LeaveRequestService service = new LeaveRequestService(
                repo, mapper, mock(PersonRepository.class), mock(ClassSessionRepository.class),
                mock(StudentEnrollmentRepository.class), mock(StudentSessionBookingRepository.class),
                mock(SessionAttendanceRepository.class), mock(UserRepository.class),
                contextResolver, mock(NotificationEngine.class));

        UUID userId = UUID.randomUUID();
        UUID coachPersonId = UUID.randomUUID();
        UUID studentPersonId = UUID.randomUUID();
        LeaveRequest lr = new LeaveRequest();
        lr.setLeaveRequestId(UUID.randomUUID());
        lr.setPerson(Person.builder().personId(studentPersonId).build());
        lr.setClassSession(ClassSession.builder().classSessionId(UUID.randomUUID()).build());
        lr.setStatus(LeaveRequestStatus.PENDING);

        LeaveRequestDTO.SimpleResponse baseSimple = new LeaveRequestDTO.SimpleResponse(
                lr.getLeaveRequestId(), null, null, null, LeaveRequestPurpose.EARLY_LEAVE,
                true, LeaveRequestStatus.PENDING, null, null);
        when(mapper.toSimpleResponse(lr)).thenReturn(baseSimple);
        when(repo.findAllDetailedByStatusAndScope(any(), eq(userId), eq(coachPersonId), eq(false), any()))
                .thenReturn(new PageImpl<>(List.of(lr)));

        when(contextResolver.current()).thenReturn(new AccessContext(
                userId, UUID.randomUUID(), coachPersonId, null, Set.of("COACH"),
                Set.of("LEAVE_REQUEST_READ", "LEAVE_REQUEST_REVIEW")));
        var page = service.list(LeaveRequestStatus.PENDING, PageRequest.of(0, 10));
        assertThat(page.getContent().getFirst().capabilities())
                .isEqualTo(new LeaveRequestDTO.Capabilities(true, true, false));

        when(contextResolver.current()).thenReturn(new AccessContext(
                userId, UUID.randomUUID(), studentPersonId, null, Set.of("STUDENT"),
                Set.of("LEAVE_REQUEST_READ", "LEAVE_REQUEST_UPDATE")));
        when(repo.findAccessibleDetailedById(lr.getLeaveRequestId(), userId, studentPersonId, false))
                .thenReturn(Optional.of(lr));
        LeaveRequestDTO.Response baseDetail = new LeaveRequestDTO.Response(
                lr.getLeaveRequestId(), null, null, null, null, null, null, null, null, null,
                LeaveRequestPurpose.EARLY_LEAVE, "sick", true, LeaveRequestStatus.PENDING,
                null, null, null, null, null, null);
        when(mapper.toResponse(lr)).thenReturn(baseDetail);
        var detail = service.get(lr.getLeaveRequestId());
        assertThat(detail.capabilities()).isEqualTo(new LeaveRequestDTO.Capabilities(false, false, true));
    }

    @Test
    void marketingContentAndTeamEvaluateCapabilitiesFromAccessService() {
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
        MarketingTeamMemberRepository members = mock(MarketingTeamMemberRepository.class);
        MarketingContentContributorRepository contributors = mock(MarketingContentContributorRepository.class);
        MarketingTeamRepository teams = mock(MarketingTeamRepository.class);
        MarketingContentRepository contents = mock(MarketingContentRepository.class);
        MarketingAccessService access = new MarketingAccessService(
                mock(TenantMembershipRepository.class), contextResolver, members, contributors,
                teams, contents, mock(UserPersonRepository.class));

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID contentId = UUID.randomUUID();
        when(contextResolver.current()).thenReturn(new AccessContext(
                userId, UUID.randomUUID(), UUID.randomUUID(), null, Set.of("MARKETER"),
                Set.of("MARKETING_CONTENT_READ", "MARKETING_CONTENT_UPDATE", "MARKETING_CONTENT_SYNC_UPDATE",
                        "MARKETING_TEAM_READ", "MARKETING_TEAM_UPDATE", "MARKETING_TEAM_MEMBER_CREATE")));

        MarketingTeam team = new MarketingTeam();
        team.setMarketingTeamId(teamId);
        MarketingContent content = new MarketingContent();
        content.setMarketingContentId(contentId);
        content.setPrimaryUser(User.builder().userId(userId).build());
        content.setMarketingTeam(team);

        when(contents.findByTenantIdAndMarketingContentId(tenantId, contentId)).thenReturn(Optional.of(content));
        when(teams.findByTenantIdAndMarketingTeamId(tenantId, teamId)).thenReturn(Optional.of(team));
        when(members.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(tenantId, teamId, userId))
                .thenReturn(true);

        MarketingContentMapper contentMapper = mock(MarketingContentMapper.class);
        when(contentMapper.toResponse(content)).thenReturn(new MarketingContentDTO.Response(
                contentId, teamId, null, userId, MarketingPlatform.FACEBOOK, null,
                "https://fb.com/1", "t", null, null, null,
                0L, 0L, 0L, 0L, 0L, MarketingSyncStatus.PENDING, null, null, null, 0L, null, null, null, null, null, null));
        MarketingContentService contentService = new MarketingContentService(
                contents, contentMapper, access, List.of(), mock(TransactionTemplate.class),
                mock(RateLimitingService.class), mock(MarketingSocialAccountService.class),
                mock(MarketingContentContributorService.class));

        MarketingTeamMapper teamMapper = mock(MarketingTeamMapper.class);
        when(teamMapper.toResponse(team)).thenReturn(new MarketingTeamDTO.Response(
                teamId, "Team A", null, MarketingTeamStatus.ACTIVE, null, null, 0L));
        MarketingTeamService teamService = new MarketingTeamService(teams, teamMapper, access);

        try (MockedStatic<TenantContext> tc = org.mockito.Mockito.mockStatic(TenantContext.class)) {
            tc.when(TenantContext::requireTenantId).thenReturn(tenantId);
            MarketingContentDTO.Response cRes = contentService.get(contentId);
            assertThat(cRes.capabilities()).isEqualTo(new MarketingContentDTO.Capabilities(true, true, true));

            MarketingTeamDTO.Response tRes = teamService.get(teamId);
            assertThat(tRes.capabilities()).isEqualTo(new MarketingTeamDTO.Capabilities(true, true, false));
        }
    }

    @Test
    void personGetEvaluatesCapabilitiesWithWalletAccessPolicy() {
        PersonRepository personRepo = mock(PersonRepository.class);
        PersonMapper mapper = mock(PersonMapper.class);
        CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);

        PersonService service = new PersonService(
                personRepo, mock(WalletRepository.class), mapper, mock(PersonCodePolicy.class),
                mock(PositionRepository.class), null, mock(SupabaseStorageService.class),
                mock(PersonAvatarUrlCacheService.class), mock(PersonFaceImageUrlResolver.class));
        ReflectionTestUtils.setField(service, "accessContextResolver", contextResolver);
        ReflectionTestUtils.setField(service, "walletAccessPolicy", new WalletAccessPolicy());

        UUID targetPersonId = UUID.randomUUID();
        UUID activePersonId = UUID.randomUUID();
        Person person = Person.builder().personId(targetPersonId).fullName("Student A").build();
        PersonDTO.Response base = new PersonDTO.Response(
                targetPersonId, "Student A", true, LocalDate.of(2012, 1, 1),
                null, null, "VQ1", null, PersonStatus.ACTIVE, LocalDate.now(),
                null, null, null, null);
        when(personRepo.findById(targetPersonId)).thenReturn(Optional.of(person));
        when(mapper.toResponse(person)).thenReturn(base);
        when(contextResolver.current()).thenReturn(new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), activePersonId, null, Set.of("COACH"),
                Set.of("PERSON_READ", "PERSON_UPDATE", "WALLET_READ")));

        try (MockedStatic<SecurityUtil> sec = org.mockito.Mockito.mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getJwt).thenReturn(Optional.of(mock(Jwt.class)));
            PersonDTO.Response res = service.get(targetPersonId);
            assertThat(res.capabilities()).isEqualTo(
                    new PersonDTO.Capabilities(true, false, true, false));
        }
    }
}
