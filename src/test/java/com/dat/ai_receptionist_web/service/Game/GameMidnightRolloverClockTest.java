package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.GameExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayerStats;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.GetDailyMissionsResponse;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.PracticeQuotaDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerStatsRepository;
import com.dat.ai_receptionist_web.repository.Game.GameRewardLedgerRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class GameMidnightRolloverClockTest {
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Mock private GameMissionDayRepository missionDayRepo;
    @Mock private GameContentCatalogRepository catalogRepo;
    @Mock private GamePlayerRepository playerRepo;
    @Mock private GameActivityRecordRepository activityRepo;
    @Mock private GamePlayerStatsRepository playerStatsRepo;
    @Mock private GameRewardLedgerRepository rewardLedgerRepo;
    @Mock private GameQuizBankService quizBank;

    private final Map<LocalDate, GameMissionDay> daysByDate = new HashMap<>();
    private GamePlayerStats playerStats;

    private GameMissionSupport support;
    private GameMissionAssignmentService assignmentService;
    private GameCharacterStatFormService statFormService;

    @BeforeEach
    void setUp() {
        GameStatFormProperties statProps = new GameStatFormProperties();
        statFormService = new GameCharacterStatFormService(
                playerStatsRepo, rewardLedgerRepo, statProps, null);
        GameExperimentalProperties expProps = new GameExperimentalProperties();
        expProps.setAcceptanceEnabled(true);
        GameExperimentalFeatureFlagsService flagsService = new GameExperimentalFeatureFlagsService(expProps);
        ObjectMapper objectMapper = new ObjectMapper();
        support = new GameMissionSupport(objectMapper, missionDayRepo, activityRepo, catalogRepo);
        assignmentService = new GameMissionAssignmentService(
                missionDayRepo, catalogRepo, playerRepo, support, statFormService, flagsService, objectMapper, quizBank);

        playerStats = new GamePlayerStats();
        playerStats.setId(UUID.randomUUID());
        playerStats.setTenantId(TENANT_ID);
        playerStats.setStudentId(STUDENT_ID);
        playerStats.setLastQualifiedStr(LocalDate.of(2026, 12, 14));

        lenient().when(quizBank.getApprovedPool(eq(TENANT_ID), any(), eq("EASY")))
                .thenReturn(Collections.nCopies(10, null));
        lenient().when(playerStatsRepo.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.of(playerStats));
        lenient().when(playerStatsRepo.findByTenantIdAndStudentIdForUpdate(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.of(playerStats));
        lenient().when(playerStatsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(playerStatsRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(activityRepo.findByTenantIdAndStudentIdAndActivityTypeAndStatusIn(any(), any(), any(), any()))
                .thenReturn(List.of());
        lenient().when(playerRepo.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(Optional.empty());

        List<GameContentCatalog> templates = List.of(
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
        lenient().when(catalogRepo.findReleasedMissionTemplatesForTenant(TENANT_ID)).thenReturn(templates);
        lenient().when(catalogRepo.findMissionTemplateByCodeAndVersionForTenant(eq(TENANT_ID), any(), anyInt()))
                .thenAnswer(inv -> {
                    String tid = inv.getArgument(1);
                    return templates.stream().filter(t -> t.getCode().equals(tid)).toList();
                });

        lenient().when(missionDayRepo.findByTenantIdAndStudentIdAndBusinessDateAndMissionGroup(
                        eq(TENANT_ID), eq(STUDENT_ID), any(), eq(GameMissionSupport.DAILY_MISSION_GROUP)))
                .thenAnswer(inv -> Optional.ofNullable(daysByDate.get(inv.getArgument(2))));
        lenient().when(missionDayRepo.save(any())).thenAnswer(inv -> {
            GameMissionDay d = inv.getArgument(0);
            if (d.getId() == null) d.setId(UUID.randomUUID());
            daysByDate.put(d.getBusinessDate(), d);
            return d;
        });
        lenient().when(missionDayRepo.saveAndFlush(any())).thenAnswer(inv -> {
            GameMissionDay d = inv.getArgument(0);
            if (d.getId() == null) d.setId(UUID.randomUUID());
            daysByDate.put(d.getBusinessDate(), d);
            return d;
        });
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
                + ",\"difficultyProfiles\":{\"EASY\":{\"targetCount\":10,\"maxDurationSec\":25}}"
                + ",\"safetyEligibility\":{},\"experimentalEconomyFlag\":false,\"released\":true}");
        return t;
    }

    @Test
    void midnightAsiaHoChiMinhRollsOverAssignmentQuotaQuizUnlockAndFormDecay() {
        ZoneId vn = ZoneId.of("Asia/Ho_Chi_Minh");
        Instant beforeMidnight = ZonedDateTime.of(2026, 12, 16, 23, 59, 59, 0, vn).toInstant();
        Instant afterMidnight = ZonedDateTime.of(2026, 12, 17, 0, 0, 0, 0, vn).toInstant();

        assignmentService.setClockForTest(Clock.fixed(beforeMidnight, vn));
        GetDailyMissionsResponse day1 = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID);
        UUID day1AssignmentId = day1.assignment().slots().getFirst().dailyAssignmentId();
        assertEquals("2026-12-16", day1.assignment().businessDate());

        GameMissionDay day1Entity = daysByDate.get(LocalDate.of(2026, 12, 16));
        List<EmbeddedSlot> day1Slots = support.readSlots(day1Entity);
        for (EmbeddedSlot s : day1Slots) {
            if ("PHY_1".equals(s.getSlotId())) {
                for (EmbeddedEntitlement e : s.getEntitlements()) {
                    if (e.getEntitlementIndex() <= 3) {
                        e.setStatus("CONSUMED");
                        if (e.getEntitlementIndex() == 3) e.setUnlockProofId(UUID.randomUUID());
                    }
                }
            }
        }
        support.writeSlots(day1Entity, day1Slots);

        PracticeQuotaDto day1Quota = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID).quotasBySlot().get("PHY_1");
        assertEquals(4, day1Quota.completedRewardedCount());

        assignmentService.setClockForTest(Clock.fixed(afterMidnight, vn));
        GetDailyMissionsResponse day2 = assignmentService.getDailyMissions(TENANT_ID, STUDENT_ID);
        UUID day2AssignmentId = day2.assignment().slots().getFirst().dailyAssignmentId();

        assertEquals("2026-12-17", day2.assignment().businessDate());
        assertNotEquals(day1AssignmentId, day2AssignmentId);

        PracticeQuotaDto day2Quota = day2.quotasBySlot().get("PHY_1");
        assertEquals(0, day2Quota.completedRewardedCount());
        assertEquals(3, day2Quota.freeEntitlementsRemaining());
        assertEquals(2, day2Quota.unlockableEntitlementsRemaining());

        GameMissionDay day2Entity = daysByDate.get(LocalDate.of(2026, 12, 17));
        EmbeddedSlot day2Phy1 = support.findSlot(support.readSlots(day2Entity), "PHY_1").orElseThrow();
        assertEquals(5, day2Phy1.getEntitlements().size());
        assertEquals("AVAILABLE", day2Phy1.getEntitlements().get(0).getStatus());
        assertEquals("LOCKED", day2Phy1.getEntitlements().get(3).getStatus());
        assertNull(day2Phy1.getEntitlements().get(3).getUnlockProofId());

        ActiveFormDto formDay2 = statFormService.getActiveForm(TENANT_ID, STUDENT_ID, LocalDate.ofInstant(afterMidnight, vn));
        assertTrue(formDay2.buckets().get("STR").value() < 100.0,
                "STR form should decay after 00:00 Asia/Ho_Chi_Minh rollover");
    }
}
