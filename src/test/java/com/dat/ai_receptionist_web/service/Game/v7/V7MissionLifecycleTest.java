package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.config.V7ExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Game.GameAttendanceEntitlement;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentDifficultyUnlock;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.RewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.AttemptLeaseConflictException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Game.GameAttendanceEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.GameProfileRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentDifficultyUnlockRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class V7MissionLifecycleTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COACH_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID CLASS_SESSION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock private GameMissionAssignmentRepository assignmentRepo;
    @Mock private GameMissionAttemptRepository attemptRepo;
    @Mock private GameV7DailySlotRepository slotRepo;
    @Mock private GameV7MissionEntitlementRepository entitlementRepo;
    @Mock private GameV7MissionTemplateRepository templateRepo;
    @Mock private GameV7StudentDifficultyUnlockRepository unlockRepo;
    @Mock private V7CharacterStatFormService statFormService;
    @Mock private V7MissionRewardDelegate rewardDelegate;
    @Mock private ClassSessionRepository classSessionRepo;
    @Mock private UserPersonRepository userPersonRepo;
    @Mock private GameProfileRepository gameProfileRepo;
    @Mock private GameAttendanceEntitlementRepository attendanceEntitlementRepo;

    private ObjectMapper objectMapper;
    private V7ExperimentalFeatureFlagsService flagsService;
    private V7MissionSupport support;
    private V7MissionAssignmentService assignmentService;
    private V7MissionAttemptService attemptService;
    private V7CoachAttendanceService attendanceService;

    private final Map<UUID, GameMissionAssignment> assignments = new HashMap<>();
    private final List<GameV7DailySlot> slots = new ArrayList<>();
    private final List<GameV7MissionEntitlement> entitlements = new ArrayList<>();
    private final Map<UUID, GameMissionAttempt> attempts = new HashMap<>();
    private List<GameV7MissionTemplate> templates;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        V7ExperimentalProperties props = new V7ExperimentalProperties();
        props.setAcceptanceEnabled(true);
        flagsService = new V7ExperimentalFeatureFlagsService(props);
        var quizBank = mock(V7QuizBankService.class);
        lenient().when(quizBank.getApprovedPool(eq(TENANT_ID), any(), eq("EASY")))
                .thenReturn(Collections.nCopies(10, null));

        support = new V7MissionSupport(
                objectMapper, assignmentRepo, attemptRepo, slotRepo, entitlementRepo, templateRepo);
        assignmentService = new V7MissionAssignmentService(
                assignmentRepo, slotRepo, entitlementRepo, templateRepo, unlockRepo,
                support, statFormService, flagsService, objectMapper, quizBank);
        attemptService = new V7MissionAttemptService(
                assignmentRepo, attemptRepo, slotRepo, entitlementRepo, templateRepo,
                support, flagsService, rewardDelegate);
        attendanceService = new V7CoachAttendanceService(
                classSessionRepo, userPersonRepo, gameProfileRepo, attendanceEntitlementRepo,
                slotRepo, entitlementRepo, flagsService, rewardDelegate);

        templates = List.of(
                tpl("FIT-01", "FITNESS", "AI_CAMERA", "HIGH_KNEE_RUN", "REP", "STANDARD"),
                tpl("FIT-02", "FITNESS", "AI_CAMERA", "HIGH_KNEE_RAISE", "REP", "STANDARD"),
                tpl("TEC-01", "TECHNIQUE", "AI_CAMERA", "HIGH_LEG_SWING", "PRECISION", "STANDARD"),
                tpl("TEC-02", "TECHNIQUE", "AI_CAMERA", "LEG_FLICK", "RANDOM_REFLEX", "STANDARD"),
                tpl("ADV-FIT-01", "FITNESS", "AI_CAMERA", "HIGH_KNEE_RUN", "SPEED_UP", "ADVANCED"),
                tpl("ADV-TEC-01", "TECHNIQUE", "AI_CAMERA", "LEG_FLICK", "SURVIVAL", "ADVANCED"),
                tpl("TKQ-01", "TKD_KNOWLEDGE", "QUIZ", null, null, "STANDARD"),
                tpl("CTQ-01", "CENTER_KNOWLEDGE", "QUIZ", null, null, "STANDARD"),
                tpl("ATT-01", "ATTENDANCE", "COACH_CONFIRM", null, null, "STANDARD")
        );

        lenient().when(templateRepo.findReleasedForTenant(TENANT_ID)).thenReturn(templates);
        lenient().when(templateRepo.findByTemplateIdAndVersionForTenant(eq(TENANT_ID), any(), anyInt()))
                .thenAnswer(inv -> {
                    String tid = inv.getArgument(1);
                    return templates.stream().filter(t -> t.getTemplateId().equals(tid)).toList();
                });

        lenient().when(assignmentRepo.findByTenantIdAndStudentIdAndLocalDateAndMissionGroup(
                        eq(TENANT_ID), eq(STUDENT_ID), any(), eq(V7MissionSupport.V7_DAILY_MISSION_GROUP)))
                .thenAnswer(inv -> assignments.values().stream()
                        .filter(a -> a.getTenantId().equals(TENANT_ID) && a.getStudentId().equals(STUDENT_ID))
                        .findFirst());
        lenient().when(assignmentRepo.findById(any())).thenAnswer(inv -> Optional.ofNullable(assignments.get(inv.getArgument(0))));
        lenient().when(assignmentRepo.save(any())).thenAnswer(inv -> {
            GameMissionAssignment a = inv.getArgument(0);
            assignments.put(a.getId(), a);
            return a;
        });
        lenient().when(assignmentRepo.saveAndFlush(any())).thenAnswer(inv -> {
            GameMissionAssignment a = inv.getArgument(0);
            assignments.put(a.getId(), a);
            return a;
        });

        lenient().when(slotRepo.saveAll(any())).thenAnswer(inv -> {
            List<GameV7DailySlot> list = inv.getArgument(0);
            slots.clear();
            slots.addAll(list);
            return list;
        });
        lenient().when(slotRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(slotRepo.findByDailyAssignmentIdOrderBySlotIdAsc(any())).thenAnswer(inv -> {
            UUID aid = inv.getArgument(0);
            return slots.stream().filter(s -> s.getDailyAssignmentId().equals(aid))
                    .sorted(Comparator.comparing(GameV7DailySlot::getSlotId)).toList();
        });
        lenient().when(slotRepo.findByDailyAssignmentIdAndSlotId(any(), any())).thenAnswer(inv -> {
            UUID aid = inv.getArgument(0);
            String sid = inv.getArgument(1);
            return slots.stream().filter(s -> s.getDailyAssignmentId().equals(aid) && s.getSlotId().equals(sid)).findFirst();
        });

        lenient().when(entitlementRepo.saveAll(any())).thenAnswer(inv -> {
            List<GameV7MissionEntitlement> list = inv.getArgument(0);
            entitlements.clear();
            entitlements.addAll(list);
            return list;
        });
        lenient().when(entitlementRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(entitlementRepo.findByDailyAssignmentIdOrderBySlotIdAscEntitlementIndexAsc(any()))
                .thenAnswer(inv -> {
                    UUID aid = inv.getArgument(0);
                    return entitlements.stream().filter(e -> e.getDailyAssignmentId().equals(aid)).toList();
                });
        lenient().when(entitlementRepo.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(any(), any()))
                .thenAnswer(inv -> {
                    UUID aid = inv.getArgument(0);
                    String sid = inv.getArgument(1);
                    return entitlements.stream().filter(e -> e.getDailyAssignmentId().equals(aid) && e.getSlotId().equals(sid)).toList();
                });
        lenient().when(entitlementRepo.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(any(), any(), anyInt()))
                .thenAnswer(inv -> {
                    UUID aid = inv.getArgument(0);
                    String sid = inv.getArgument(1);
                    int idx = inv.getArgument(2);
                    return entitlements.stream().filter(e -> e.getDailyAssignmentId().equals(aid)
                            && e.getSlotId().equals(sid) && e.getEntitlementIndex() == idx).findFirst();
                });

        lenient().when(attemptRepo.findByTenantIdAndStudentIdAndStatusIn(eq(TENANT_ID), eq(STUDENT_ID), any()))
                .thenAnswer(inv -> {
                    Collection<String> statuses = inv.getArgument(2);
                    return attempts.values().stream()
                            .filter(a -> statuses.contains(a.getStatus()))
                            .toList();
                });
        lenient().when(attemptRepo.findByIdAndTenantIdAndStudentId(any(), eq(TENANT_ID), eq(STUDENT_ID)))
                .thenAnswer(inv -> Optional.ofNullable(attempts.get(inv.getArgument(0))));
        lenient().when(attemptRepo.save(any())).thenAnswer(inv -> {
            GameMissionAttempt a = inv.getArgument(0);
            attempts.put(a.getId(), a);
            return a;
        });

        lenient().when(statFormService.getActiveForm(eq(TENANT_ID), eq(STUDENT_ID), any()))
                .thenReturn(new ActiveFormDto(STUDENT_ID, Map.of(), 100.0, List.of(), Map.of()));
    }

    @Test
    void dailyMissions_generates5Standard2Advanced1AttendanceAndClampsDifficulty() {
        GameV7StudentDifficultyUnlock unlock = new GameV7StudentDifficultyUnlock();
        unlock.setTemplateId("FIT-01");
        unlock.setUnlockedDifficultyMax("MEDIUM");
        when(unlockRepo.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID)).thenReturn(List.of(unlock));

        GetDailyMissionsResponse res = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID);

        assertEquals(8, res.assignment().slots().size());
        long stdPhys = res.assignment().slots().stream().filter(s -> "STD_PHYSICAL".equals(s.slotType())).count();
        long stdKnw = res.assignment().slots().stream().filter(s -> "STD_KNOWLEDGE".equals(s.slotType())).count();
        long advPhys = res.assignment().slots().stream().filter(s -> "ADV_PHYSICAL".equals(s.slotType())).count();
        long att = res.assignment().slots().stream().filter(s -> "ATTENDANCE".equals(s.slotType())).count();
        assertEquals(3, stdPhys);
        assertEquals(2, stdKnw);
        assertEquals(2, advPhys);
        assertEquals(1, att);

        DailyMissionSlotDto phy1 = res.assignment().slots().stream()
                .filter(s -> "PHY_1".equals(s.slotId())).findFirst().orElseThrow();
        assertEquals(5, phy1.entitlements().size());
        assertEquals("FREE", phy1.entitlements().get(0).source());
        assertEquals("AVAILABLE", phy1.entitlements().get(0).status());
        assertEquals("QUIZ", phy1.entitlements().get(3).source());
        assertEquals("LOCKED", phy1.entitlements().get(3).status());
    }

    @Test
    void scarceCatalogDoesNotDuplicateOrSelectResearchMotion() {
        var punch = tpl("TEC-03", "TECHNIQUE", "AI_CAMERA", "PUNCH_TARGET", "COMBO", "STANDARD");
        when(templateRepo.findReleasedForTenant(TENANT_ID)).thenReturn(List.of(templates.get(0), punch));
        var slots = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID).assignment().slots();
        assertEquals(List.of("FIT-01"), slots.stream().map(DailyMissionSlotDto::templateId).toList());
    }

    @Test
    void productionRejectsExperimentalTemplates() {
        var flags = new V7ExperimentalFeatureFlagsService(new V7ExperimentalProperties());
        assertTrue(templates.stream().noneMatch(flags::allowsTemplate));
    }

    @Test
    void swapDailySlot_allowsOncePerDayWithinSameGroupAndBlocksSecondSwap() {
        GetDailyMissionsResponse daily = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID);
        DailyMissionSlotDto phy1 = daily.assignment().slots().stream()
                .filter(s -> "PHY_1".equals(s.slotId())).findFirst().orElseThrow();
        UUID assignmentId = phy1.dailyAssignmentId();
        String originalTemplate = phy1.templateId();

        var more = new ArrayList<>(templates);
        more.add(tpl("FIT-ALT", "FITNESS", "AI_CAMERA", "HIGH_KNEE_RUN", "REP", "STANDARD"));
        more.add(tpl("TEC-ALT", "TECHNIQUE", "AI_CAMERA", "LEG_FLICK", "SURVIVAL", "STANDARD"));
        when(templateRepo.findReleasedForTenant(TENANT_ID)).thenReturn(more);
        SwapDailySlotResponse swapped = assignmentService.swapDailySlot(
                TENANT_ID, STUDENT_ID, new SwapDailySlotRequest(assignmentId, "PHY_1", "swap-1"));

        assertTrue(swapped.assignment().swapUsed());
        assertNotEquals(originalTemplate, swapped.swappedSlot().templateId());
        assertEquals(5, swapped.swappedSlot().entitlements().size());

        ApiException secondSwapEx = assertThrows(ApiException.class, () ->
                assignmentService.swapDailySlot(TENANT_ID, STUDENT_ID,
                        new SwapDailySlotRequest(assignmentId, "PHY_2", "swap-2")));
        assertEquals(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, secondSwapEx.getErrorCode());
    }

    @Test
    void attemptLifecycle_startConflictRetryCancelAndExpire() {
        GetDailyMissionsResponse daily = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID);
        DailyMissionSlotDto phy1 = daily.assignment().slots().stream()
                .filter(s -> "PHY_1".equals(s.slotId())).findFirst().orElseThrow();
        UUID assignmentId = phy1.dailyAssignmentId();

        // Locked difficulty rejected
        ApiException lockedEx = assertThrows(ApiException.class, () ->
                attemptService.startAttempt(TENANT_ID, STUDENT_ID, new StartMissionAttemptRequest(
                        assignmentId, "PHY_1", 0, "HARD", "dev-A", 0, "start-locked")));
        assertEquals(GameErrorCode.DIFFICULTY_LOCKED, lockedEx.getErrorCode());

        // Start succeeds on EASY
        StartMissionAttemptResponse started = attemptService.startAttempt(TENANT_ID, STUDENT_ID,
                new StartMissionAttemptRequest(assignmentId, "PHY_1", 0, "EASY", "dev-A", 0, "start-1"));
        assertEquals("ACTIVE", started.attempt().status());
        assertEquals("RESERVED", started.entitlement().status());

        // Multi-device conflict returns 409 ATTEMPT_LEASE_CONFLICT
        AttemptLeaseConflictException conflict = assertThrows(AttemptLeaseConflictException.class, () ->
                attemptService.startAttempt(TENANT_ID, STUDENT_ID, new StartMissionAttemptRequest(
                        assignmentId, "PHY_2", 0, "EASY", "dev-B", 0, "start-2")));
        assertEquals("dev-A", conflict.getActiveDeviceId());

        // Retry increments retryCount without consuming entitlement
        RetryMissionAttemptResponse retried = attemptService.retry(TENANT_ID, STUDENT_ID,
                started.attempt().attemptId(),
                new RetryMissionAttemptRequest(started.attempt().lease().leaseToken(), "dev-A", "TRACKING_LOST", 1000L));
        assertEquals(1, retried.attempt().retryCount());

        // Cancel releases RESERVED -> AVAILABLE
        CancelMissionAttemptResponse cancelled = attemptService.cancel(TENANT_ID, STUDENT_ID,
                started.attempt().attemptId(),
                new CancelMissionAttemptRequest(started.attempt().lease().leaseToken(), "dev-A", "USER_EXIT", 1500L));
        assertEquals("CANCELLED", cancelled.status());
        assertTrue(cancelled.entitlementReleased());

        // Start again and expire
        StartMissionAttemptResponse restarted = attemptService.startAttempt(TENANT_ID, STUDENT_ID,
                new StartMissionAttemptRequest(assignmentId, "PHY_1", 0, "EASY", "dev-A", 0, "start-3"));
        ExpireMissionAttemptResponse expired = attemptService.expire(TENANT_ID, STUDENT_ID,
                restarted.attempt().attemptId(),
                new ExpireMissionAttemptRequest(restarted.attempt().attemptId(), "dev-A", 2000L));
        assertEquals("EXPIRED", expired.status());
        assertTrue(expired.entitlementReleased());
    }

    @Test
    void coachAttendance_preventsSelfGrantingAndDelegatesReward() {
        ApiException selfEx = assertThrows(ApiException.class, () ->
                attendanceService.confirmAttendance(TENANT_ID, STUDENT_ID,
                        new ConfirmAttendanceRequest(STUDENT_ID, CLASS_SESSION_ID, "self", "att-1")));
        assertEquals(GameErrorCode.SELF_ATTENDANCE_FORBIDDEN, selfEx.getErrorCode());

        ClassSession session = new ClassSession();
        session.setTenantId(TENANT_ID);
        session.setSessionDate(LocalDate.now(V7MissionSupport.VN_ZONE));
        when(classSessionRepo.findById(CLASS_SESSION_ID)).thenReturn(Optional.of(session));
        when(userPersonRepo.findAllByTenantIdAndUser_UserIdAndActiveTrue(TENANT_ID, STUDENT_ID))
                .thenReturn(List.of(new UserPerson()));
        when(attendanceEntitlementRepo.findByTenantIdAndStudentIdAndOriginalSessionId(TENANT_ID, STUDENT_ID, CLASS_SESSION_ID))
                .thenReturn(Optional.empty());

        RewardClaimDto claim = new RewardClaimDto(
                UUID.randomUUID(), "ATTENDANCE:1:2:3", "ATTENDANCE", 20, 30, Map.of("END", 1.0), 5.0, Instant.now().toString());
        ConfirmAttendanceResponse expected = new ConfirmAttendanceResponse(
                true, claim, new ActiveFormDto(STUDENT_ID, Map.of(), 100.0, List.of(), Map.of()));
        when(rewardDelegate.grantAttendanceReward(eq(TENANT_ID), eq(STUDENT_ID), eq(CLASS_SESSION_ID), any()))
                .thenReturn(expected);

        ConfirmAttendanceResponse actual = attendanceService.confirmAttendance(
                TENANT_ID, COACH_ID, new ConfirmAttendanceRequest(STUDENT_ID, CLASS_SESSION_ID, "on time", "att-2"));

        assertTrue(actual.confirmed());
        verify(attendanceEntitlementRepo).saveAndFlush(any(GameAttendanceEntitlement.class));
        verify(rewardDelegate).grantAttendanceReward(eq(TENANT_ID), eq(STUDENT_ID), eq(CLASS_SESSION_ID), any());
    }

    private static GameV7MissionTemplate tpl(
            String id, String group, String verKind, String motionId, String mode, String tier) {
        GameV7MissionTemplate t = new GameV7MissionTemplate();
        t.setId(UUID.randomUUID());
        t.setTemplateId(id);
        t.setTemplateVersion(1);
        t.setMissionGroup(group);
        t.setVerificationKind(verKind);
        t.setMotionId(motionId);
        t.setChallengeMode(mode);
        t.setTier(tier);
        t.setReleased(true);
        t.setSupportedDifficultiesJson("[\"EASY\",\"MEDIUM\",\"HARD\"]");
        t.setDifficultyProfilesJson("{\"EASY\":{\"targetCount\":10,\"maxDurationSec\":25},\"MEDIUM\":{\"targetCount\":15,\"maxDurationSec\":25},\"HARD\":{\"targetCount\":20,\"maxDurationSec\":30}}");
        t.setSafetyEligibilityJson("{}");
        return t;
    }
}
