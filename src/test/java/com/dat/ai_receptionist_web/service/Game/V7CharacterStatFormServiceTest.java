package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameCommanderAxisScore;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7CoachRestOverride;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7RewardClaim;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentStatForm;
import com.dat.ai_receptionist_web.dto.Game.v7.V7GameDtos.PhysicalSnapshotDto;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.GetCharacterStatsAndFormResponse;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.repository.Game.GameCommanderAxisScoreRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7CoachRestOverrideRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7RewardClaimRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentStatFormRepository;
import com.dat.ai_receptionist_web.service.Game.v7.V7CharacterStatFormService;
import com.dat.ai_receptionist_web.service.Game.v7.V7PhysicalStatAdapter;
import com.dat.ai_receptionist_web.service.Game.v7.V7StatFormProperties;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class V7CharacterStatFormServiceTest {
    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Mock private GameV7StudentStatFormRepository statFormRepository;
    @Mock private GameV7CoachRestOverrideRepository restOverrideRepository;
    @Mock private GameV7RewardClaimRepository rewardClaimRepository;
    @Mock private GameCommanderAxisScoreRepository commanderAxisScoreRepository;

    private V7StatFormProperties properties;
    private V7CharacterStatFormService service;
    private V7PhysicalStatAdapter physicalStatAdapter;

    private GameV7StudentStatForm storedStatForm;
    private List<GameV7CoachRestOverride> storedRestOverrides;
    private List<GameCommanderAxisScore> storedLegacyScores;

    @BeforeEach
    void setUp() {
        properties = new V7StatFormProperties();
        service = new V7CharacterStatFormService(
                statFormRepository,
                restOverrideRepository,
                rewardClaimRepository,
                commanderAxisScoreRepository,
                properties
        );
        physicalStatAdapter = new V7PhysicalStatAdapter(commanderAxisScoreRepository, statFormRepository);

        storedStatForm = null;
        storedRestOverrides = new ArrayList<>();
        storedLegacyScores = new ArrayList<>();

        lenient().when(statFormRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.ofNullable(storedStatForm));
        lenient().when(statFormRepository.findForUpdateByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.ofNullable(storedStatForm));
        lenient().when(statFormRepository.save(any(GameV7StudentStatForm.class)))
                .thenAnswer(inv -> {
                    storedStatForm = inv.getArgument(0);
                    return storedStatForm;
                });
        lenient().when(statFormRepository.saveAndFlush(any(GameV7StudentStatForm.class)))
                .thenAnswer(inv -> {
                    storedStatForm = inv.getArgument(0);
                    return storedStatForm;
                });
        lenient().when(restOverrideRepository.findByTenantIdAndStudentIdAndRestDateBetweenOrderByRestDateAsc(
                        eq(TENANT_ID), eq(STUDENT_ID), any(), any()))
                .thenAnswer(inv -> {
                    LocalDate from = inv.getArgument(2);
                    LocalDate to = inv.getArgument(3);
                    return storedRestOverrides.stream()
                            .filter(r -> !r.getRestDate().isBefore(from) && !r.getRestDate().isAfter(to))
                            .toList();
                });
        lenient().when(commanderAxisScoreRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> storedLegacyScores);
        lenient().when(rewardClaimRepository.findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(TENANT_ID, STUDENT_ID))
                .thenReturn(List.of());
    }

    @Test
    void statGrowthIsMonotonicBoundedByDailyCapAndIgnoresSeventhAxis() {
        LocalDate day1 = LocalDate.of(2026, 12, 16);
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("STR", 0.5);
        weights.put("SPD", 0.5);
        weights.put("DISCIPLINE_7TH", 1.0); // Must be ignored

        // HARD difficulty: base=4, qualityBonusMax=2, quality=1.0 -> raw=6 (hits daily cap 6)
        StatFormUpdateResult res1 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "HARD", 1.0, true, 1.0, day1
        );
        assertEquals(3, res1.stats().axes().get("STR"));
        assertEquals(3, res1.stats().axes().get("SPD"));
        assertFalse(res1.stats().axes().containsKey("DISCIPLINE_7TH"));
        assertEquals(6, res1.stats().axes().size());
        assertEquals(6, res1.stats().dailyStatPointsUsed());

        // Second mission same day: daily cap exhausted -> 0 stat growth
        StatFormUpdateResult res2 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "HARD", 1.0, true, 1.0, day1
        );
        assertEquals(3, res2.stats().axes().get("STR"));
        assertEquals(3, res2.stats().axes().get("SPD"));
        assertTrue(res2.statDeltas().isEmpty());

        // Next day: daily cap resets
        LocalDate day2 = day1.plusDays(1);
        StatFormUpdateResult res3 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "EASY", 0.0, true, 1.0, day2
        );
        assertEquals(4, res3.stats().axes().get("STR"));
        assertEquals(4, res3.stats().axes().get("SPD"));
    }

    @Test
    void bridgesLegacyFourAxisScoresWithoutDataLoss() {
        storedLegacyScores.add(legacyAxis("STRENGTH", 72));
        storedLegacyScores.add(legacyAxis("ENDURANCE", 64));
        storedLegacyScores.add(legacyAxis("SPEED", 80));
        storedLegacyScores.add(legacyAxis("FLEXIBILITY", 58));

        GetCharacterStatsAndFormResponse response = service.getCharacterStatsAndForm(TENANT_ID, STUDENT_ID);
        assertEquals(72, response.stats().axes().get("STR"));
        assertEquals(64, response.stats().axes().get("END"));
        assertEquals(80, response.stats().axes().get("SPD"));
        assertEquals(58, response.stats().axes().get("REF"));
        assertEquals(58, response.stats().axes().get("ACC"));
        assertEquals(0, response.stats().axes().get("INT"));

        PhysicalSnapshotDto snapshot = physicalStatAdapter.loadPhysicalSnapshot(TENANT_ID, STUDENT_ID);
        assertEquals(72.0, snapshot.strength(), 0.01);
        assertEquals(64.0, snapshot.endurance(), 0.01);
        assertEquals(80.0, snapshot.speed(), 0.01);
        assertEquals(58.0, snapshot.agility(), 0.01);
    }

    @Test
    void activeFormGracePeriodAcceleratingDecayFloorAndIdempotency() {
        LocalDate day0 = LocalDate.of(2026, 12, 1);
        service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, Map.of("STR", 1.0), "HARD", 1.0, true, 1.0, day0
        );

        // Day 1 & Day 2: grace period (no decay)
        ActiveFormDto day1Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(1));
        assertEquals(100, day1Form.buckets().get("STR").value());

        ActiveFormDto day2Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(2));
        assertEquals(100, day2Form.buckets().get("STR").value());

        // Day 3: -2 -> 98
        ActiveFormDto day3Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(3));
        assertEquals(98, day3Form.buckets().get("STR").value());

        // Idempotent repeat call on Day 3: still 98
        ActiveFormDto day3Repeat = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(3));
        assertEquals(98, day3Repeat.buckets().get("STR").value());

        // Day 4: -4 -> 94, Day 5: -6 -> 88
        ActiveFormDto day5Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(5));
        assertEquals(88, day5Form.buckets().get("STR").value());

        // Day 30: floored at 50, and P_str is NEVER reduced
        ActiveFormDto day30Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(30));
        assertEquals(50, day30Form.buckets().get("STR").value());
        assertTrue(storedStatForm.getPStr() > 0);
    }

    @Test
    void coachRestOverrideFreezesDecayAndKnowledgeDoesNotRestorePhysicalForm() {
        LocalDate day0 = LocalDate.of(2026, 12, 1);
        service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, Map.of("STR", 1.0), "EASY", 0.0, true, 1.0, day0
        );

        // Mark day 1, 2, 3 as coach-approved rest dates -> only day 4 & 5 are inactive non-rest (grace!)
        storedRestOverrides.add(restDate(day0.plusDays(1)));
        storedRestOverrides.add(restDate(day0.plusDays(2)));
        storedRestOverrides.add(restDate(day0.plusDays(3)));

        ActiveFormDto day5Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(5));
        assertEquals(100, day5Form.buckets().get("STR").value());
        assertEquals(3, day5Form.restFreezeDates().size());

        // Now advance to day 10 without rest -> STR decays below 100
        ActiveFormDto day10Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(10));
        double decayedStrForm = day10Form.buckets().get("STR").value();
        assertTrue(decayedStrForm < 100.0);

        // Knowledge mission on day 10 must NOT restore physical STR form
        StatFormUpdateResult knowRes = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, Map.of("INT", 1.0), "EASY", 1.0, false, 1.0, day0.plusDays(10)
        );
        assertEquals(decayedStrForm, knowRes.activeForm().buckets().get("STR").value());
    }

    @Test
    void recentClaimsAreReturnedByProfileStats() {
        GameV7RewardClaim claim = new GameV7RewardClaim();
        claim.setId(UUID.randomUUID());
        claim.setTenantId(TENANT_ID);
        claim.setStudentId(STUDENT_ID);
        claim.setClaimKey("MISSION:123:PHY_1:0");
        claim.setRewardType("MISSION_PHYSICAL");
        claim.setCoinsAmount(50);
        claim.setExpAmount(25);
        claim.setCreatedAt(Instant.now());

        lenient().when(rewardClaimRepository.findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(TENANT_ID, STUDENT_ID))
                .thenReturn(List.of(claim));

        GetCharacterStatsAndFormResponse response = service.getCharacterStatsAndForm(TENANT_ID, STUDENT_ID);
        assertEquals(1, response.recentClaims().size());
        assertEquals("MISSION:123:PHY_1:0", response.recentClaims().get(0).businessKey());
    }

    private GameCommanderAxisScore legacyAxis(String axis, int score) {
        GameCommanderAxisScore s = new GameCommanderAxisScore();
        s.setId(UUID.randomUUID());
        s.setTenantId(TENANT_ID);
        s.setStudentId(STUDENT_ID);
        s.setAxis(axis);
        s.setConfirmedScoreB(score);
        s.setProtocolVersion(1);
        s.setLastMeasuredAt(Instant.now());
        return s;
    }

    private GameV7CoachRestOverride restDate(LocalDate date) {
        GameV7CoachRestOverride o = new GameV7CoachRestOverride();
        o.setId(UUID.randomUUID());
        o.setTenantId(TENANT_ID);
        o.setStudentId(STUDENT_ID);
        o.setRestDate(date);
        o.setReasonType("REST");
        o.setApprovedByUserId(UUID.randomUUID());
        return o;
    }
}
