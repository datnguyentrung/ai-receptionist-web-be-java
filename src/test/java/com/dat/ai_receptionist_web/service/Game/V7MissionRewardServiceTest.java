package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.V7ExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentDifficultyUnlock;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.AttendanceFormOutcome;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.QuizRewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7RewardClaimRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentDifficultyUnlockRepository;
import com.dat.ai_receptionist_web.service.Game.v7.V7CharacterStatFormService;
import com.dat.ai_receptionist_web.service.Game.v7.V7ExperimentalFeatureFlagsService;
import com.dat.ai_receptionist_web.service.Game.v7.V7MissionRewardService;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class V7MissionRewardServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ASSIGNMENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID ATTEMPT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock private GameMissionAttemptRepository attemptRepository;
    @Mock private GameMissionAssignmentRepository assignmentRepository;
    @Mock private GameV7DailySlotRepository dailySlotRepository;
    @Mock private GameV7MissionEntitlementRepository entitlementRepository;
    @Mock private GameV7MissionTemplateRepository templateRepository;
    @Mock private GameV7RewardClaimRepository rewardClaimRepository;
    @Mock private GameV7StudentDifficultyUnlockRepository difficultyUnlockRepository;
    @Mock private GameProfileEconomyService economyService;
    @Mock private V7CharacterStatFormService statFormService;

    private V7MissionRewardService service;
    private LocalDate todayVn;

    @BeforeEach
    void setUp() {
        V7ExperimentalFeatureFlagsService flagsService =
                new V7ExperimentalFeatureFlagsService(new V7ExperimentalProperties());
        service = new V7MissionRewardService(
                attemptRepository,
                assignmentRepository,
                dailySlotRepository,
                entitlementRepository,
                templateRepository,
                rewardClaimRepository,
                difficultyUnlockRepository,
                economyService,
                statFormService,
                flagsService,
                new ObjectMapper()
        );
        todayVn = LocalDate.now(V7MissionRewardService.VN_ZONE);
    }

    @Test
    void verifyAndRewardAttempt_passingAttempt_exceedingTargetGivesZeroExtraReward_andUnlocksMedium() {
        GameMissionAssignment assignment = baseAssignment();
        GameV7DailySlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01");
        GameV7MissionEntitlement entitlement = baseEntitlement("PHY_1", 0, "RESERVED", ATTEMPT_ID);
        GameMissionAttempt attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameV7MissionTemplate template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        stubCommonLookups(assignment, slot, entitlement, attempt, template);
        when(rewardClaimRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID), isNull(),
                eq("MISSION:" + ASSIGNMENT_ID + ":PHY_1:0"), eq("MISSION_PHYSICAL"), eq(30), eq(40), any()))
                .thenReturn(1);
        when(difficultyUnlockRepository.findByTenantIdAndStudentIdAndTemplateId(TENANT_ID, STUDENT_ID, "FIT-01"))
                .thenReturn(Optional.empty());
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(0.85), eq(true), eq(1.0), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(List.of(entitlement));

        // validCount = 50 exceeds targetCount = 12 -> must still grant exact base 30 coins / 40 exp
        FinishMissionAttemptRequest req = new FinishMissionAttemptRequest(
                "lease-1", "dev-1", "5.0.1", 50, 0, 50, 0.85, 18000L,
                new MotionEventsSummaryDto(50, 50, 0, 0, 0, 0.85, 120.0),
                "idem-1"
        );

        FinishMissionAttemptResponse res = service.verifyAndRewardAttempt(TENANT_ID, STUDENT_ID, ATTEMPT_ID, req);

        assertTrue(res.result().passed());
        assertEquals(30, res.result().rewards().coins());
        assertEquals(40, res.result().rewards().exp());
        assertEquals("MEDIUM", res.result().nextUnlockedDifficulty());
        assertEquals("CONSUMED", entitlement.getStatus());
        assertEquals("VERIFIED", attempt.getStatus());
        verify(economyService).applyLedgerMutation(STUDENT_ID, "G", 30, "MISSION_PHYSICAL",
                "MISSION:" + ASSIGNMENT_ID + ":PHY_1:0");
        verify(economyService).grantAccountXp(STUDENT_ID, 40);
        verify(difficultyUnlockRepository).save(any(GameV7StudentDifficultyUnlock.class));
    }

    @Test
    void verifyAndRewardAttempt_uncalibratedQualityForcedZero_andAdvancedMultiplierApplied() {
        GameMissionAssignment assignment = baseAssignment();
        GameV7DailySlot slot = baseSlot("ADV_1", "ADV_PHYSICAL", "ADV-FIT-01");
        GameV7MissionEntitlement entitlement = baseEntitlement("ADV_1", 0, "RESERVED", ATTEMPT_ID);
        GameMissionAttempt attempt = baseAttempt("ADV_1", "ADV-FIT-01", "EASY", 0);
        GameV7MissionTemplate template = baseTemplate("ADV-FIT-01", "ADVANCED",
                "{\"baseCoins\":50,\"baseExp\":70,\"advancedMultiplier\":1.5}");

        stubCommonLookups(assignment, slot, entitlement, attempt, template);
        when(rewardClaimRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID), isNull(),
                eq("MISSION:" + ASSIGNMENT_ID + ":ADV_1:0"), eq("MISSION_PHYSICAL"), eq(75), eq(105), any()))
                .thenReturn(1);
        when(difficultyUnlockRepository.findByTenantIdAndStudentIdAndTemplateId(TENANT_ID, STUDENT_ID, "ADV-FIT-01"))
                .thenReturn(Optional.empty());
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(0.0), eq(true), eq(1.5), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "ADV_1"))
                .thenReturn(List.of(entitlement));

        // avgQualityScore == 0.0 -> uncalibrated -> qualityFactor forced to 0.0
        FinishMissionAttemptRequest req = new FinishMissionAttemptRequest(
                "lease-1", "dev-1", "5.0.1", 12, 1, 10, 0.99, 20000L,
                new MotionEventsSummaryDto(13, 12, 1, 0, 0, 0.0, null),
                "idem-adv-1"
        );

        FinishMissionAttemptResponse res = service.verifyAndRewardAttempt(TENANT_ID, STUDENT_ID, ATTEMPT_ID, req);

        assertTrue(res.result().passed());
        assertEquals(0.0, res.result().qualityFactor());
        assertEquals(75, res.result().rewards().coins());
        assertEquals(105, res.result().rewards().exp());
        assertEquals(0, assignment.getStandardCompletedCount()); // ADV never counts toward STD milestones
    }

    @Test
    void verifyAndRewardAttempt_unscorableReleasesEntitlementWithZeroRewards() {
        GameMissionAssignment assignment = baseAssignment();
        GameV7DailySlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01");
        GameV7MissionEntitlement entitlement = baseEntitlement("PHY_1", 0, "RESERVED", ATTEMPT_ID);
        GameMissionAttempt attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameV7MissionTemplate template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        stubCommonLookups(assignment, slot, entitlement, attempt, template);
        when(statFormService.getCharacterStatsAndForm(TENANT_ID, STUDENT_ID)).thenReturn(sampleStatsResponse());
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(List.of(entitlement));

        FinishMissionAttemptRequest req = new FinishMissionAttemptRequest(
                "lease-1", "dev-1", "5.0.1", 0, 0, 0, 0.0, 8000L,
                new MotionEventsSummaryDto(5, 0, 0, 0, 5, 0.0, null),
                "idem-unscorable"
        );

        FinishMissionAttemptResponse res = service.verifyAndRewardAttempt(TENANT_ID, STUDENT_ID, ATTEMPT_ID, req);

        assertFalse(res.result().passed());
        assertEquals("TRACKING_LOST", res.result().verificationReason());
        assertEquals("AVAILABLE", entitlement.getStatus());
        assertNull(entitlement.getReservedAttemptId());
        verifyNoInteractions(economyService);
    }

    @Test
    void verifyAndRewardAttempt_rejectsInvalidBounds() {
        GameMissionAssignment assignment = baseAssignment();
        GameV7DailySlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01");
        GameV7MissionEntitlement entitlement = baseEntitlement("PHY_1", 0, "RESERVED", ATTEMPT_ID);
        GameMissionAttempt attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameV7MissionTemplate template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        stubCommonLookups(assignment, slot, entitlement, attempt, template);

        FinishMissionAttemptRequest req = new FinishMissionAttemptRequest(
                "lease-1", "dev-1", "5.0.1", 999, 0, 999, 0.9, 10000L,
                new MotionEventsSummaryDto(999, 999, 0, 0, 0, 0.9, null),
                "idem-bad"
        );

        assertThrows(ApiException.class,
                () -> service.verifyAndRewardAttempt(TENANT_ID, STUDENT_ID, ATTEMPT_ID, req));
    }

    @Test
    void grantAttendanceReward_isIdempotentOnConflict() {
        UUID sessionId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        String key = "ATTENDANCE:" + TENANT_ID + ":" + STUDENT_ID + ":" + sessionId;
        when(rewardClaimRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID), isNull(),
                eq(key), eq("ATTENDANCE"), eq(20), eq(30), any()))
                .thenReturn(1);
        when(statFormService.applyAttendanceFormBoost(TENANT_ID, STUDENT_ID, todayVn))
                .thenReturn(new AttendanceFormOutcome(5.0, sampleActiveForm()));

        ConfirmAttendanceResponse res = service.grantAttendanceReward(TENANT_ID, STUDENT_ID, sessionId, todayVn);

        assertTrue(res.confirmed());
        assertEquals(20, res.rewardClaim().coinsDelta());
        verify(economyService).applyLedgerMutation(STUDENT_ID, "G", 20, "ATTENDANCE", key);
        verify(economyService).applyLedgerMutation(STUDENT_ID, "J", 1, "ATTENDANCE", key);
        verify(economyService).grantAccountXp(STUDENT_ID, 30);
    }

    @Test
    void grantDailyQuizReward_triggersMilestone2WhenSecondStandardCompleted() {
        GameMissionAssignment assignment = baseAssignment();
        assignment.setStandardCompletedCount(1);
        GameV7DailySlot slot = baseSlot("KNW_1", "STD_KNOWLEDGE", "TKQ-01");
        GameV7MissionTemplate template = baseTemplate("TKQ-01", "STANDARD", "{\"baseCoins\":25,\"baseExp\":35}");

        when(assignmentRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(assignment));
        when(dailySlotRepository.findByDailyAssignmentIdAndSlotId(ASSIGNMENT_ID, "KNW_1"))
                .thenReturn(Optional.of(slot));
        when(templateRepository.findByTemplateIdAndVersionForTenant(TENANT_ID, "TKQ-01", 1))
                .thenReturn(List.of(template));
        when(rewardClaimRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID), isNull(),
                eq("MISSION:" + ASSIGNMENT_ID + ":KNW_1:0"), eq("MISSION_QUIZ"), eq(25), eq(35), any()))
                .thenReturn(1);
        when(rewardClaimRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID), isNull(),
                eq("MILESTONE:" + TENANT_ID + ":" + STUDENT_ID + ":" + todayVn + ":2"),
                eq("DAILY_MILESTONE"), eq(40), eq(50), any()))
                .thenReturn(1);
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(1.0), eq(false), eq(1.0), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());

        QuizRewardClaimDto claim = service.grantDailyQuizReward(
                TENANT_ID, STUDENT_ID, ASSIGNMENT_ID, "KNW_1", todayVn, "quiz-idem-1");

        assertEquals(25, claim.coinsDelta());
        assertEquals(2, assignment.getStandardCompletedCount());
        verify(economyService).applyLedgerMutation(STUDENT_ID, "G", 40, "DAILY_MILESTONE",
                "MILESTONE:" + TENANT_ID + ":" + STUDENT_ID + ":" + todayVn + ":2");
    }

    private void stubCommonLookups(
            GameMissionAssignment assignment,
            GameV7DailySlot slot,
            GameV7MissionEntitlement entitlement,
            GameMissionAttempt attempt,
            GameV7MissionTemplate template
    ) {
        when(attemptRepository.findByIdAndTenantIdAndStudentId(ATTEMPT_ID, TENANT_ID, STUDENT_ID))
                .thenReturn(Optional.of(attempt));
        when(assignmentRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(assignment));
        when(dailySlotRepository.findByDailyAssignmentIdAndSlotId(ASSIGNMENT_ID, slot.getSlotId()))
                .thenReturn(Optional.of(slot));
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                ASSIGNMENT_ID, slot.getSlotId(), 0))
                .thenReturn(Optional.of(entitlement));
        when(templateRepository.findByTemplateIdAndVersionForTenant(TENANT_ID, template.getTemplateId(), 1))
                .thenReturn(List.of(template));
    }

    private GameMissionAssignment baseAssignment() {
        GameMissionAssignment a = new GameMissionAssignment();
        a.setId(ASSIGNMENT_ID);
        a.setTenantId(TENANT_ID);
        a.setStudentId(STUDENT_ID);
        a.setLocalDate(todayVn);
        a.setBusinessDate(todayVn);
        a.setMissionGroup("DAILY");
        a.setTemplateId("DAILY");
        a.setParamsJson("{}");
        return a;
    }

    private GameV7DailySlot baseSlot(String slotId, String slotType, String templateId) {
        GameV7DailySlot s = new GameV7DailySlot();
        s.setId(UUID.randomUUID());
        s.setTenantId(TENANT_ID);
        s.setStudentId(STUDENT_ID);
        s.setDailyAssignmentId(ASSIGNMENT_ID);
        s.setBusinessDate(todayVn);
        s.setSlotId(slotId);
        s.setSlotType(slotType);
        s.setTemplateId(templateId);
        s.setTemplateVersion(1);
        s.setMissionGroup("FITNESS");
        s.setPlayableDifficulty("EASY");
        s.setUnlockedDifficultyMax("EASY");
        s.setEligible(true);
        return s;
    }

    private GameV7MissionEntitlement baseEntitlement(String slotId, int index, String status, UUID reservedAttemptId) {
        GameV7MissionEntitlement e = new GameV7MissionEntitlement();
        e.setId(UUID.randomUUID());
        e.setTenantId(TENANT_ID);
        e.setStudentId(STUDENT_ID);
        e.setDailyAssignmentId(ASSIGNMENT_ID);
        e.setSlotId(slotId);
        e.setEntitlementIndex(index);
        e.setSource("FREE");
        e.setStatus(status);
        e.setReservedAttemptId(reservedAttemptId);
        return e;
    }

    private GameMissionAttempt baseAttempt(String slotId, String templateId, String difficulty, int entIdx) {
        GameMissionAttempt a = new GameMissionAttempt();
        a.setId(ATTEMPT_ID);
        a.setTenantId(TENANT_ID);
        a.setStudentId(STUDENT_ID);
        a.setAssignmentId(ASSIGNMENT_ID);
        a.setSlotId(slotId);
        a.setEntitlementIndex(entIdx);
        a.setTemplateId(templateId);
        a.setTemplateVersion(1);
        a.setDifficulty(difficulty);
        a.setChallengeMode("REP");
        a.setMotionId("HIGH_KNEE_RUN");
        a.setAlgorithmVersion("5.0.1");
        a.setStatus("ACTIVE");
        a.setLeaseToken("lease-1");
        a.setDeviceId("dev-1");
        a.setStartedAt(Instant.now().minusSeconds(20));
        a.setExpiresAt(Instant.now().plusSeconds(60));
        a.setLeaseExpiresAt(Instant.now().plusSeconds(60));
        return a;
    }

    private GameV7MissionTemplate baseTemplate(String templateId, String tier, String rewardPolicyJson) {
        GameV7MissionTemplate t = new GameV7MissionTemplate();
        t.setId(UUID.randomUUID());
        t.setTemplateId(templateId);
        t.setTemplateVersion(1);
        t.setMissionGroup("FITNESS");
        t.setVerificationKind("AI_CAMERA");
        t.setExperimentalEconomyFlag(false);
        t.setChallengeMode("REP");
        t.setMotionId("HIGH_KNEE_RUN");
        t.setTier(tier);
        t.setSupportedDifficultiesJson("[\"EASY\",\"MEDIUM\",\"HARD\"]");
        t.setDifficultyProfilesJson("{\"EASY\":{\"targetCount\":12,\"maxDurationSec\":25}}");
        t.setStatWeightsJson("{\"END\":0.5,\"SPD\":0.5}");
        t.setRewardPolicyJson(rewardPolicyJson);
        t.setReleased(true);
        return t;
    }

    private V7MissionStatFormDtos.ActiveFormDto sampleActiveForm() {
        return new V7MissionStatFormDtos.ActiveFormDto(
                STUDENT_ID, Map.of(), 100.0, List.of(), Map.of());
    }

    private V7MissionStatFormDtos.CharacterStatGrowthDto sampleStats() {
        return new V7MissionStatFormDtos.CharacterStatGrowthDto(
                STUDENT_ID, Map.of("END", 1.0, "SPD", 1.0), 2.0, 12.0, 1, Instant.now().toString());
    }

    private StatFormUpdateResult sampleStatUpdateResult() {
        return new StatFormUpdateResult(
                Map.of("END", 1.0, "SPD", 1.0),
                0.0,
                sampleStats(),
                sampleActiveForm()
        );
    }

    private GetCharacterStatsAndFormResponse sampleStatsResponse() {
        return new GetCharacterStatsAndFormResponse(
                sampleStats(), sampleActiveForm(), List.of());
    }
}
