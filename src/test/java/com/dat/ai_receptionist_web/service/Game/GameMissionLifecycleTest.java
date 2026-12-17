package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.GameExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameAttendanceEntitlement;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.RewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.AttemptLeaseConflictException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameAttendanceEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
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
class GameMissionLifecycleTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COACH_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID CLASS_SESSION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock private GameMissionDayRepository missionDayRepo;
    @Mock private GameActivityRecordRepository activityRepo;
    @Mock private GameContentCatalogRepository catalogRepo;
    @Mock private GamePlayerRepository playerRepo;
    @Mock private GameCharacterStatFormService statFormService;
    @Mock private GameMissionRewardDelegate rewardDelegate;
    @Mock private ClassSessionRepository classSessionRepo;
    @Mock private UserPersonRepository userPersonRepo;
    @Mock private GameAttendanceEntitlementRepository attendanceEntitlementRepo;

    private ObjectMapper objectMapper;
    private GameExperimentalFeatureFlagsService flagsService;
    private GameMissionSupport support;
    private GameMissionAssignmentService assignmentService;
    private GameMissionAttemptService attemptService;
    private GameCoachAttendanceService attendanceService;

    private final Map<UUID, GameMissionDay> days = new HashMap<>();
    private final Map<UUID, GameActivityRecord> attempts = new HashMap<>();
    private List<GameContentCatalog> templates;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        GameExperimentalProperties props = new GameExperimentalProperties();
        props.setAcceptanceEnabled(true);
        flagsService = new GameExperimentalFeatureFlagsService(props);
        var quizBank = mock(GameQuizBankService.class);
        lenient().when(quizBank.getApprovedPool(any(), eq("EASY")))
                .thenReturn(Collections.nCopies(10, null));

        support = new GameMissionSupport(objectMapper, missionDayRepo, activityRepo, catalogRepo);
        assignmentService = new GameMissionAssignmentService(
                missionDayRepo, catalogRepo, playerRepo, support, statFormService, flagsService, objectMapper, quizBank);
        attemptService = new GameMissionAttemptService(
                missionDayRepo, activityRepo, catalogRepo, support, flagsService, rewardDelegate, objectMapper);
        attendanceService = new GameCoachAttendanceService(
                classSessionRepo, userPersonRepo, playerRepo, attendanceEntitlementRepo,
                missionDayRepo, support, flagsService, rewardDelegate);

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

        lenient().when(catalogRepo.findReleasedMissionTemplates()).thenReturn(templates);
        lenient().when(catalogRepo.findMissionTemplateByCodeAndVersion(any(), anyInt()))
                .thenAnswer(inv -> {
                    String tid = inv.getArgument(0);
                    return templates.stream().filter(t -> t.getCode().equals(tid)).toList();
                });

        lenient().when(playerRepo.findByStudentId(STUDENT_ID)).thenReturn(Optional.empty());
        lenient().when(missionDayRepo.findByStudentIdAndBusinessDateAndMissionGroup(
                        eq(STUDENT_ID), any(), eq(GameMissionSupport.DAILY_MISSION_GROUP)))
                .thenAnswer(inv -> days.values().stream()
                        .filter(d -> d.getStudentId().equals(STUDENT_ID))
                        .findFirst());
        lenient().when(missionDayRepo.findById(any())).thenAnswer(inv -> Optional.ofNullable(days.get(inv.getArgument(0))));
        lenient().when(missionDayRepo.findByIdForUpdate(any())).thenAnswer(inv -> Optional.ofNullable(days.get(inv.getArgument(0))));
        lenient().when(missionDayRepo.save(any())).thenAnswer(inv -> {
            GameMissionDay d = inv.getArgument(0);
            days.put(d.getId(), d);
            return d;
        });
        lenient().when(missionDayRepo.saveAndFlush(any())).thenAnswer(inv -> {
            GameMissionDay d = inv.getArgument(0);
            days.put(d.getId(), d);
            return d;
        });

        lenient().when(activityRepo.findByStudentIdAndActivityTypeAndStatusIn(
                        eq(STUDENT_ID), eq(GameActivityRecord.TYPE_MISSION), any()))
                .thenAnswer(inv -> {
                    Collection<String> statuses = inv.getArgument(2);
                    return attempts.values().stream()
                            .filter(a -> statuses.contains(a.getStatus()))
                            .toList();
                });
        lenient().when(activityRepo.findByIdAndStudentIdAndActivityType(
                        any(), eq(STUDENT_ID), eq(GameActivityRecord.TYPE_MISSION)))
                .thenAnswer(inv -> Optional.ofNullable(attempts.get(inv.getArgument(0))));
        lenient().when(activityRepo.save(any())).thenAnswer(inv -> {
            GameActivityRecord a = inv.getArgument(0);
            attempts.put(a.getId(), a);
            return a;
        });

        lenient().when(statFormService.getActiveForm(eq(STUDENT_ID), any()))
                .thenReturn(new ActiveFormDto(STUDENT_ID, Map.of(), 100.0, List.of(), Map.of()));
    }

    @Test
    void dailyMissions_generates5Standard2Advanced1AttendanceAndClampsDifficulty() {
        GamePlayer player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setStudentId(STUDENT_ID);
        player.setDifficultyUnlocks("{\"FIT-01\":{\"unlockedDifficultyMax\":\"MEDIUM\"}}");
        when(playerRepo.findByStudentId(STUDENT_ID)).thenReturn(Optional.of(player));

        GetDailyMissionsResponse res = assignmentService.getDailyMissions(STUDENT_ID);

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
    void scarceCatalogDoesNotSelectResearchMotionAndFallsBackToAvailableTemplates() {
        var punch = tpl("TEC-03", "TECHNIQUE", "AI_CAMERA", "PUNCH_TARGET", "COMBO", "STANDARD");
        when(catalogRepo.findReleasedMissionTemplates()).thenReturn(List.of(templates.get(0), punch));
        var slots = assignmentService.getDailyMissions(STUDENT_ID).assignment().slots();
        assertFalse(slots.isEmpty());
        assertFalse(slots.stream().anyMatch(s -> "TEC-03".equals(s.templateId())));
        assertTrue(slots.stream().allMatch(s -> "FIT-01".equals(s.templateId())));
    }

    @Test
    void dailyMissions_fallsBackToTkdKnowledgeWhenCenterKnowledgeHasNoQuizQuestions() {
        var quizBank = mock(GameQuizBankService.class);
        when(quizBank.getApprovedPool("TKD_KNOWLEDGE", "EASY")).thenReturn(Collections.nCopies(10, null));
        when(quizBank.getApprovedPool("CENTER_KNOWLEDGE", "EASY")).thenReturn(List.of());
        var fallbackAssignment = new GameMissionAssignmentService(
                missionDayRepo, catalogRepo, playerRepo, support, statFormService, flagsService, objectMapper, quizBank);

        GetDailyMissionsResponse res = fallbackAssignment.getDailyMissions(STUDENT_ID);
        assertEquals(8, res.assignment().slots().size());
        long knwCount = res.assignment().slots().stream().filter(s -> "STD_KNOWLEDGE".equals(s.slotType())).count();
        assertEquals(2, knwCount);
    }

    @Test
    void dailyMissions_selfHealsExistingIncompleteUnstartedDayTo8Slots() {
        GameMissionDay incomplete = new GameMissionDay();
        incomplete.setId(UUID.randomUUID());
        incomplete.setStudentId(STUDENT_ID);
        incomplete.setBusinessDate(LocalDate.now(GameMissionSupport.VN_ZONE));
        incomplete.setMissionGroup(GameMissionSupport.DAILY_MISSION_GROUP);
        incomplete.setSlotsJson("[]");
        days.put(incomplete.getId(), incomplete);

        GetDailyMissionsResponse res = assignmentService.getDailyMissions(STUDENT_ID);
        assertEquals(8, res.assignment().slots().size());
    }

    @Test
    void swapDailySlot_allowsOncePerDayWithinSameGroupAndBlocksSecondSwap() {
        GetDailyMissionsResponse daily = assignmentService.getDailyMissions(STUDENT_ID);
        DailyMissionSlotDto phy1 = daily.assignment().slots().stream()
                .filter(s -> "PHY_1".equals(s.slotId())).findFirst().orElseThrow();
        UUID assignmentId = phy1.dailyAssignmentId();
        String originalTemplate = phy1.templateId();

        var more = new ArrayList<>(templates);
        more.add(tpl("FIT-ALT", "FITNESS", "AI_CAMERA", "HIGH_KNEE_RUN", "REP", "STANDARD"));
        more.add(tpl("TEC-ALT", "TECHNIQUE", "AI_CAMERA", "LEG_FLICK", "SURVIVAL", "STANDARD"));
        when(catalogRepo.findReleasedMissionTemplates()).thenReturn(more);
        SwapDailySlotResponse swapped = assignmentService.swapDailySlot(
                STUDENT_ID, new SwapDailySlotRequest(assignmentId, "PHY_1", "swap-1"));

        assertTrue(swapped.assignment().swapUsed());
        assertNotEquals(originalTemplate, swapped.swappedSlot().templateId());
        assertEquals(5, swapped.swappedSlot().entitlements().size());

        ApiException secondSwapEx = assertThrows(ApiException.class, () ->
                assignmentService.swapDailySlot(STUDENT_ID,
                        new SwapDailySlotRequest(assignmentId, "PHY_2", "swap-2")));
        assertEquals(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, secondSwapEx.getErrorCode());
    }

    @Test
    void attemptLifecycle_startConflictRetryCancelAndExpire() {
        GetDailyMissionsResponse daily = assignmentService.getDailyMissions(STUDENT_ID);
        DailyMissionSlotDto phy1 = daily.assignment().slots().stream()
                .filter(s -> "PHY_1".equals(s.slotId())).findFirst().orElseThrow();
        UUID assignmentId = phy1.dailyAssignmentId();

        // Locked difficulty rejected
        ApiException lockedEx = assertThrows(ApiException.class, () ->
                attemptService.startAttempt(STUDENT_ID, new StartMissionAttemptRequest(
                        assignmentId, "PHY_1", 0, "HARD", "dev-A", 0, "start-locked")));
        assertEquals(GameErrorCode.DIFFICULTY_LOCKED, lockedEx.getErrorCode());

        // Start succeeds on EASY
        StartMissionAttemptResponse started = attemptService.startAttempt(STUDENT_ID,
                new StartMissionAttemptRequest(assignmentId, "PHY_1", 0, "EASY", "dev-A", 0, "start-1"));
        assertEquals("ACTIVE", started.attempt().status());
        assertEquals("RESERVED", started.entitlement().status());

        // Multi-device conflict returns 409 ATTEMPT_LEASE_CONFLICT
        AttemptLeaseConflictException conflict = assertThrows(AttemptLeaseConflictException.class, () ->
                attemptService.startAttempt(STUDENT_ID, new StartMissionAttemptRequest(
                        assignmentId, "PHY_2", 0, "EASY", "dev-B", 0, "start-2")));
        assertEquals("dev-A", conflict.getActiveDeviceId());

        // Retry increments retryCount without consuming entitlement
        RetryMissionAttemptResponse retried = attemptService.retry(STUDENT_ID,
                started.attempt().attemptId(),
                new RetryMissionAttemptRequest(started.attempt().lease().leaseToken(), "dev-A", "TRACKING_LOST", 1000L));
        assertEquals(1, retried.attempt().retryCount());

        // Cancel releases RESERVED -> AVAILABLE
        CancelMissionAttemptResponse cancelled = attemptService.cancel(STUDENT_ID,
                started.attempt().attemptId(),
                new CancelMissionAttemptRequest(started.attempt().lease().leaseToken(), "dev-A", "USER_EXIT", 1500L));
        assertEquals("CANCELLED", cancelled.status());
        assertTrue(cancelled.entitlementReleased());

        // Start again and expire
        StartMissionAttemptResponse restarted = attemptService.startAttempt(STUDENT_ID,
                new StartMissionAttemptRequest(assignmentId, "PHY_1", 0, "EASY", "dev-A", 0, "start-3"));
        ExpireMissionAttemptResponse expired = attemptService.expire(STUDENT_ID,
                restarted.attempt().attemptId(),
                new ExpireMissionAttemptRequest(restarted.attempt().attemptId(), "dev-A", 2000L));
        assertEquals("EXPIRED", expired.status());
        assertTrue(expired.entitlementReleased());
    }

    @Test
    void coachAttendance_preventsSelfGrantingAndDelegatesReward() {
        ApiException selfEx = assertThrows(ApiException.class, () ->
                attendanceService.confirmAttendance(STUDENT_ID,
                        new ConfirmAttendanceRequest(STUDENT_ID, CLASS_SESSION_ID, "self", "att-1")));
        assertEquals(GameErrorCode.SELF_ATTENDANCE_FORBIDDEN, selfEx.getErrorCode());

        ClassSession session = new ClassSession();
        session.setTenantId(TENANT_ID);
        session.setSessionDate(LocalDate.now(GameMissionSupport.VN_ZONE));
        when(classSessionRepo.findById(CLASS_SESSION_ID)).thenReturn(Optional.of(session));
        when(userPersonRepo.findAllByUser_UserIdAndActiveTrue(STUDENT_ID))
                .thenReturn(List.of(new UserPerson()));
        when(attendanceEntitlementRepo.findByStudentIdAndOriginalSessionId(STUDENT_ID, CLASS_SESSION_ID))
                .thenReturn(Optional.empty());

        RewardClaimDto claim = new RewardClaimDto(
                UUID.randomUUID(), "ATTENDANCE:1:2:3", "ATTENDANCE", 20, 30, Map.of("END", 1.0), 5.0, Instant.now().toString());
        ConfirmAttendanceResponse expected = new ConfirmAttendanceResponse(
                true, claim, new ActiveFormDto(STUDENT_ID, Map.of(), 100.0, List.of(), Map.of()));
        when(rewardDelegate.grantAttendanceReward(eq(STUDENT_ID), eq(CLASS_SESSION_ID), any()))
                .thenReturn(expected);

        ConfirmAttendanceResponse actual = attendanceService.confirmAttendance(
                COACH_ID, new ConfirmAttendanceRequest(STUDENT_ID, CLASS_SESSION_ID, "on time", "att-2"));

        assertTrue(actual.confirmed());
        verify(attendanceEntitlementRepo).saveAndFlush(any(GameAttendanceEntitlement.class));
        verify(rewardDelegate).grantAttendanceReward(eq(STUDENT_ID), eq(CLASS_SESSION_ID), any());
    }

    private static GameContentCatalog tpl(
            String id, String group, String verKind, String motionId, String mode, String tier) {
        GameContentCatalog t = new GameContentCatalog();
        t.setId(UUID.randomUUID());
        t.setContentType(GameContentCatalog.TYPE_MISSION_TEMPLATE);
        t.setCode(id);
        t.setContentVersion(1);
        t.setGroupName(group);
        t.setTier(tier);
        t.setStatus("RELEASED");
        String motionJson = motionId != null ? "\"" + motionId + "\"" : "null";
        String modeJson = mode != null ? "\"" + mode + "\"" : "null";
        t.setSpecJson("{\"verificationKind\":\"" + verKind + "\",\"motionId\":" + motionJson
                + ",\"challengeMode\":" + modeJson
                + ",\"supportedDifficulties\":[\"EASY\",\"MEDIUM\",\"HARD\"]"
                + ",\"difficultyProfiles\":{\"EASY\":{\"targetCount\":10,\"maxDurationSec\":25},\"MEDIUM\":{\"targetCount\":15,\"maxDurationSec\":25},\"HARD\":{\"targetCount\":20,\"maxDurationSec\":30}}"
                + ",\"safetyEligibility\":{},\"experimentalEconomyFlag\":true,\"released\":true}");
        return t;
    }
}
