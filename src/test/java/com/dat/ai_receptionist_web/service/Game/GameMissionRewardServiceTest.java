package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.GameExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import com.dat.ai_receptionist_web.domain.Game.GameRewardLedger;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.AttendanceFormOutcome;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.QuizRewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import com.dat.ai_receptionist_web.repository.Game.GameRewardLedgerRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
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
class GameMissionRewardServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ASSIGNMENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID ATTEMPT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock private GameActivityRecordRepository activityRepository;
    @Mock private GameMissionDayRepository missionDayRepository;
    @Mock private GameContentCatalogRepository catalogRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;
    @Mock private GamePlayerRepository playerRepository;
    @Mock private GameProfileEconomyService economyService;
    @Mock private GameCharacterStatFormService statFormService;

    private ObjectMapper objectMapper;
    private GameMissionSupport support;
    private GameMissionRewardService service;
    private LocalDate todayVn;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        GameExperimentalFeatureFlagsService flagsService =
                new GameExperimentalFeatureFlagsService(new GameExperimentalProperties());
        support = new GameMissionSupport(objectMapper, missionDayRepository, activityRepository, catalogRepository);
        service = new GameMissionRewardService(
                activityRepository,
                missionDayRepository,
                catalogRepository,
                rewardLedgerRepository,
                playerRepository,
                economyService,
                statFormService,
                flagsService,
                support,
                objectMapper
        );
        todayVn = LocalDate.now(GameMissionRewardService.VN_ZONE);
    }

    @Test
    void verifyAndRewardAttempt_passingAttempt_exceedingTargetGivesZeroExtraReward_andUnlocksMedium() {
        EmbeddedEntitlement entitlement = baseEntitlement(0, "RESERVED", ATTEMPT_ID);
        EmbeddedSlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01", entitlement);
        GameMissionDay day = baseDay(slot);
        GameActivityRecord attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameContentCatalog template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        GamePlayer player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setTenantId(TENANT_ID);
        player.setStudentId(STUDENT_ID);
        player.setDifficultyUnlocks("{}");

        stubCommonLookups(day, attempt, template);
        when(rewardLedgerRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID),
                eq(GameRewardLedger.ENTRY_REWARD_CLAIM),
                eq("MISSION:" + ASSIGNMENT_ID + ":PHY_1:0"), eq("G"), eq(30), isNull(), eq(40),
                eq("MISSION_PHYSICAL"), any(), isNull(), any(), any()))
                .thenReturn(1);
        when(playerRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(Optional.of(player));
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(0.85), eq(true), eq(1.0), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());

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
        assertEquals("VERIFIED", attempt.getStatus());
        EmbeddedSlot updatedSlot = support.findSlot(support.readSlots(day), "PHY_1").orElseThrow();
        assertEquals("CONSUMED", updatedSlot.getEntitlements().get(0).getStatus());
        verify(economyService).applyLedgerMutation(STUDENT_ID, "G", 30, "MISSION_PHYSICAL",
                "MISSION:" + ASSIGNMENT_ID + ":PHY_1:0");
        verify(economyService).grantAccountXp(STUDENT_ID, 40);
        verify(playerRepository).save(any(GamePlayer.class));
    }

    @Test
    void verifyAndRewardAttempt_uncalibratedQualityForcedZero_andAdvancedMultiplierApplied() {
        EmbeddedEntitlement entitlement = baseEntitlement(0, "RESERVED", ATTEMPT_ID);
        EmbeddedSlot slot = baseSlot("ADV_1", "ADV_PHYSICAL", "ADV-FIT-01", entitlement);
        GameMissionDay day = baseDay(slot);
        GameActivityRecord attempt = baseAttempt("ADV_1", "ADV-FIT-01", "EASY", 0);
        GameContentCatalog template = baseTemplate("ADV-FIT-01", "ADVANCED",
                "{\"baseCoins\":50,\"baseExp\":70,\"advancedMultiplier\":1.5}");

        GamePlayer player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setTenantId(TENANT_ID);
        player.setStudentId(STUDENT_ID);
        player.setDifficultyUnlocks("{}");

        stubCommonLookups(day, attempt, template);
        when(rewardLedgerRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID),
                eq(GameRewardLedger.ENTRY_REWARD_CLAIM),
                eq("MISSION:" + ASSIGNMENT_ID + ":ADV_1:0"), eq("G"), eq(75), isNull(), eq(105),
                eq("MISSION_PHYSICAL"), any(), isNull(), any(), any()))
                .thenReturn(1);
        when(playerRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(Optional.of(player));
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(0.0), eq(true), eq(1.5), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());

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
        assertEquals(0, day.getStandardCompletedCount());
    }

    @Test
    void verifyAndRewardAttempt_unscorableReleasesEntitlementWithZeroRewards() {
        EmbeddedEntitlement entitlement = baseEntitlement(0, "RESERVED", ATTEMPT_ID);
        EmbeddedSlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01", entitlement);
        GameMissionDay day = baseDay(slot);
        GameActivityRecord attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameContentCatalog template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        stubCommonLookups(day, attempt, template);
        when(statFormService.getCharacterStatsAndForm(TENANT_ID, STUDENT_ID)).thenReturn(sampleStatsResponse());

        FinishMissionAttemptRequest req = new FinishMissionAttemptRequest(
                "lease-1", "dev-1", "5.0.1", 0, 0, 0, 0.0, 8000L,
                new MotionEventsSummaryDto(5, 0, 0, 0, 5, 0.0, null),
                "idem-unscorable"
        );

        FinishMissionAttemptResponse res = service.verifyAndRewardAttempt(TENANT_ID, STUDENT_ID, ATTEMPT_ID, req);

        assertFalse(res.result().passed());
        assertEquals("TRACKING_LOST", res.result().verificationReason());
        EmbeddedSlot updatedSlot = support.findSlot(support.readSlots(day), "PHY_1").orElseThrow();
        assertEquals("AVAILABLE", updatedSlot.getEntitlements().get(0).getStatus());
        assertNull(updatedSlot.getEntitlements().get(0).getReservedAttemptId());
        verifyNoInteractions(economyService);
    }

    @Test
    void verifyAndRewardAttempt_rejectsInvalidBounds() {
        EmbeddedEntitlement entitlement = baseEntitlement(0, "RESERVED", ATTEMPT_ID);
        EmbeddedSlot slot = baseSlot("PHY_1", "STD_PHYSICAL", "FIT-01", entitlement);
        GameMissionDay day = baseDay(slot);
        GameActivityRecord attempt = baseAttempt("PHY_1", "FIT-01", "EASY", 0);
        GameContentCatalog template = baseTemplate("FIT-01", "STANDARD", "{\"baseCoins\":30,\"baseExp\":40}");

        stubCommonLookups(day, attempt, template);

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
        when(rewardLedgerRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID),
                eq(GameRewardLedger.ENTRY_REWARD_CLAIM),
                eq(key), eq("G"), eq(20), isNull(), eq(30),
                eq("ATTENDANCE"), any(), isNull(), any(), any()))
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
        EmbeddedEntitlement ent = baseEntitlement(0, "AVAILABLE", null);
        EmbeddedSlot slot = baseSlot("KNW_1", "STD_KNOWLEDGE", "TKQ-01", ent);
        GameMissionDay day = baseDay(slot);
        day.setStandardCompletedCount(1);
        GameContentCatalog template = baseTemplate("TKQ-01", "STANDARD", "{\"baseCoins\":25,\"baseExp\":35}");

        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day));
        when(catalogRepository.findMissionTemplateByCodeAndVersionForTenant(TENANT_ID, "TKQ-01", 1))
                .thenReturn(List.of(template));
        when(rewardLedgerRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID),
                eq(GameRewardLedger.ENTRY_REWARD_CLAIM),
                eq("MISSION:" + ASSIGNMENT_ID + ":KNW_1:0"), eq("G"), eq(25), isNull(), eq(35),
                eq("MISSION_QUIZ"), any(), isNull(), any(), any()))
                .thenReturn(1);
        when(rewardLedgerRepository.insertIgnore(any(), eq(TENANT_ID), eq(STUDENT_ID),
                eq(GameRewardLedger.ENTRY_REWARD_CLAIM),
                eq("MILESTONE:" + TENANT_ID + ":" + STUDENT_ID + ":" + todayVn + ":2"),
                eq("G"), eq(40), isNull(), eq(50),
                eq("DAILY_MILESTONE"), any(), isNull(), any(), any()))
                .thenReturn(1);
        when(statFormService.applyMissionStatAndFormGrowth(
                eq(TENANT_ID), eq(STUDENT_ID), anyMap(), eq("EASY"), eq(1.0), eq(false), eq(1.0), eq(todayVn)))
                .thenReturn(sampleStatUpdateResult());

        QuizRewardClaimDto claim = service.grantDailyQuizReward(
                TENANT_ID, STUDENT_ID, ASSIGNMENT_ID, "KNW_1", todayVn, "quiz-idem-1");

        assertEquals(25, claim.coinsDelta());
        assertEquals(2, day.getStandardCompletedCount());
        verify(economyService).applyLedgerMutation(STUDENT_ID, "G", 40, "DAILY_MILESTONE",
                "MILESTONE:" + TENANT_ID + ":" + STUDENT_ID + ":" + todayVn + ":2");
    }

    private void stubCommonLookups(
            GameMissionDay day,
            GameActivityRecord attempt,
            GameContentCatalog template
    ) {
        when(activityRepository.findByIdAndTenantIdAndStudentIdAndActivityType(
                ATTEMPT_ID, TENANT_ID, STUDENT_ID, GameActivityRecord.TYPE_MISSION))
                .thenReturn(Optional.of(attempt));
        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day));
        when(catalogRepository.findMissionTemplateByCodeAndVersionForTenant(TENANT_ID, template.getCode(), 1))
                .thenReturn(List.of(template));
    }

    private GameMissionDay baseDay(EmbeddedSlot slot) {
        GameMissionDay d = new GameMissionDay();
        d.setId(ASSIGNMENT_ID);
        d.setTenantId(TENANT_ID);
        d.setStudentId(STUDENT_ID);
        d.setBusinessDate(todayVn);
        d.setMissionGroup("DAILY");
        d.setTemplateId("DAILY");
        d.setParamsJson("{}");
        support.writeSlots(d, List.of(slot));
        return d;
    }

    private EmbeddedSlot baseSlot(String slotId, String slotType, String templateId, EmbeddedEntitlement ent) {
        EmbeddedSlot s = new EmbeddedSlot();
        s.setDailySlotId(UUID.randomUUID());
        s.setSlotId(slotId);
        s.setSlotType(slotType);
        s.setTemplateId(templateId);
        s.setTemplateVersion(1);
        s.setMissionGroup("FITNESS");
        s.setPlayableDifficulty("EASY");
        s.setUnlockedDifficultyMax("EASY");
        s.setEligible(true);
        s.setEntitlements(new ArrayList<>(List.of(ent)));
        return s;
    }

    private EmbeddedEntitlement baseEntitlement(int index, String status, UUID reservedAttemptId) {
        EmbeddedEntitlement e = new EmbeddedEntitlement();
        e.setEntitlementId(UUID.randomUUID());
        e.setEntitlementIndex(index);
        e.setSource("FREE");
        e.setStatus(status);
        e.setReservedAttemptId(reservedAttemptId);
        return e;
    }

    private GameActivityRecord baseAttempt(String slotId, String templateId, String difficulty, int entIdx) {
        GameActivityRecord a = new GameActivityRecord();
        a.setId(ATTEMPT_ID);
        a.setTenantId(TENANT_ID);
        a.setStudentId(STUDENT_ID);
        a.setMissionDayId(ASSIGNMENT_ID);
        a.setActivityType(GameActivityRecord.TYPE_MISSION);
        a.setSlotId(slotId);
        a.setEntitlementIndex(entIdx);
        a.setTemplateId(templateId);
        a.setTemplateVersion(1);
        a.setDifficulty(difficulty);
        a.setStatus("ACTIVE");
        a.setLeaseToken("lease-1");
        a.setDeviceId("dev-1");
        a.setStartedAt(Instant.now().minusSeconds(20));
        a.setExpiresAt(Instant.now().plusSeconds(60));
        a.setLeaseExpiresAt(Instant.now().plusSeconds(60));
        a.setPayloadJson("{\"challengeMode\":\"REP\",\"motionId\":\"HIGH_KNEE_RUN\",\"algorithmVersion\":\"5.0.1\",\"accountedElapsedMs\":0,\"retryCount\":0}");
        return a;
    }

    private GameContentCatalog baseTemplate(String templateId, String tier, String rewardPolicyJson) {
        GameContentCatalog t = new GameContentCatalog();
        t.setId(UUID.randomUUID());
        t.setContentType(GameContentCatalog.TYPE_MISSION_TEMPLATE);
        t.setCode(templateId);
        t.setContentVersion(1);
        t.setGroupName("FITNESS");
        t.setTier(tier);
        t.setStatus("RELEASED");
        t.setSpecJson("{\"verificationKind\":\"AI_CAMERA\",\"experimentalEconomyFlag\":false,"
                + "\"challengeMode\":\"REP\",\"motionId\":\"HIGH_KNEE_RUN\","
                + "\"supportedDifficulties\":[\"EASY\",\"MEDIUM\",\"HARD\"],"
                + "\"difficultyProfiles\":{\"EASY\":{\"targetCount\":12,\"maxDurationSec\":25}},"
                + "\"statWeights\":{\"END\":0.5,\"SPD\":0.5},"
                + "\"rewardPolicy\":" + rewardPolicyJson + ",\"released\":true}");
        return t;
    }

    private GameMissionStatFormDtos.ActiveFormDto sampleActiveForm() {
        return new GameMissionStatFormDtos.ActiveFormDto(
                STUDENT_ID, Map.of(), 100.0, List.of(), Map.of());
    }

    private GameMissionStatFormDtos.CharacterStatGrowthDto sampleStats() {
        return new GameMissionStatFormDtos.CharacterStatGrowthDto(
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
