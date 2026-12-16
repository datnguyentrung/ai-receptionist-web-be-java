package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayerStats;
import com.dat.ai_receptionist_web.domain.Game.GameRewardLedger;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.GetCharacterStatsAndFormResponse;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.PhysicalSnapshotDto;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerStatsRepository;
import com.dat.ai_receptionist_web.repository.Game.GameRewardLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class GameCharacterStatFormServiceTest {
    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Mock private GamePlayerStatsRepository playerStatsRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;
    @Mock private JdbcTemplate jdbcTemplate;

    private GameStatFormProperties properties;
    private GameCharacterStatFormService service;
    private GamePhysicalStatAdapter physicalStatAdapter;

    private GamePlayerStats storedStatForm;
    private List<LocalDate> storedRestDates;

    @BeforeEach
    void setUp() {
        properties = new GameStatFormProperties();
        service = new GameCharacterStatFormService(
                playerStatsRepository,
                rewardLedgerRepository,
                properties,
                jdbcTemplate
        );
        physicalStatAdapter = new GamePhysicalStatAdapter(playerStatsRepository);

        storedStatForm = null;
        storedRestDates = new ArrayList<>();

        lenient().when(playerStatsRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.ofNullable(storedStatForm));
        lenient().when(playerStatsRepository.findByTenantIdAndStudentIdForUpdate(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.ofNullable(storedStatForm));
        lenient().when(playerStatsRepository.save(any(GamePlayerStats.class)))
                .thenAnswer(inv -> {
                    storedStatForm = inv.getArgument(0);
                    return storedStatForm;
                });
        lenient().when(playerStatsRepository.saveAndFlush(any(GamePlayerStats.class)))
                .thenAnswer(inv -> {
                    storedStatForm = inv.getArgument(0);
                    return storedStatForm;
                });
        lenient().when(jdbcTemplate.queryForList(anyString(), eq(LocalDate.class), eq(TENANT_ID), eq(STUDENT_ID), any(), any()))
                .thenAnswer(inv -> {
                    LocalDate from = inv.getArgument(4);
                    LocalDate to = inv.getArgument(5);
                    return storedRestDates.stream()
                            .filter(d -> !d.isBefore(from) && !d.isAfter(to))
                            .sorted()
                            .toList();
                });
        lenient().when(rewardLedgerRepository.findTop20ByTenantIdAndStudentIdAndEntryTypeOrderByCreatedAtDesc(
                        TENANT_ID, STUDENT_ID, GameRewardLedger.ENTRY_REWARD_CLAIM))
                .thenReturn(List.of());
    }

    @Test
    void statGrowthIsMonotonicBoundedByDailyCapAndIgnoresSeventhAxis() {
        LocalDate day1 = LocalDate.of(2026, 12, 16);
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("STR", 0.5);
        weights.put("SPD", 0.5);
        weights.put("DISCIPLINE_7TH", 1.0); // Must be ignored

        StatFormUpdateResult res1 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "HARD", 1.0, true, 1.0, day1
        );
        assertEquals(3, res1.stats().axes().get("STR"));
        assertEquals(3, res1.stats().axes().get("SPD"));
        assertFalse(res1.stats().axes().containsKey("DISCIPLINE_7TH"));
        assertEquals(6, res1.stats().axes().size());
        assertEquals(6, res1.stats().dailyStatPointsUsed());

        StatFormUpdateResult res2 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "HARD", 1.0, true, 1.0, day1
        );
        assertEquals(3, res2.stats().axes().get("STR"));
        assertEquals(3, res2.stats().axes().get("SPD"));
        assertTrue(res2.statDeltas().isEmpty());

        LocalDate day2 = day1.plusDays(1);
        StatFormUpdateResult res3 = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, weights, "EASY", 0.0, true, 1.0, day2
        );
        assertEquals(4, res3.stats().axes().get("STR"));
        assertEquals(4, res3.stats().axes().get("SPD"));
    }

    @Test
    void loadsPhysicalSnapshotFromConsolidatedPlayerStats() {
        GamePlayerStats s = new GamePlayerStats();
        s.setId(UUID.randomUUID());
        s.setTenantId(TENANT_ID);
        s.setStudentId(STUDENT_ID);
        s.setPStr(72);
        s.setPEnd(64);
        s.setPSpd(80);
        s.setPRef(58);
        s.setPAcc(58);
        storedStatForm = s;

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

        ActiveFormDto day1Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(1));
        assertEquals(100, day1Form.buckets().get("STR").value());

        ActiveFormDto day2Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(2));
        assertEquals(100, day2Form.buckets().get("STR").value());

        ActiveFormDto day3Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(3));
        assertEquals(98, day3Form.buckets().get("STR").value());

        ActiveFormDto day3Repeat = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(3));
        assertEquals(98, day3Repeat.buckets().get("STR").value());

        ActiveFormDto day5Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(5));
        assertEquals(88, day5Form.buckets().get("STR").value());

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

        storedRestDates.add(day0.plusDays(1));
        storedRestDates.add(day0.plusDays(2));
        storedRestDates.add(day0.plusDays(3));

        ActiveFormDto day5Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(5));
        assertEquals(100, day5Form.buckets().get("STR").value());
        assertEquals(3, day5Form.restFreezeDates().size());

        ActiveFormDto day10Form = service.getActiveForm(TENANT_ID, STUDENT_ID, day0.plusDays(10));
        double decayedStrForm = day10Form.buckets().get("STR").value();
        assertTrue(decayedStrForm < 100.0);

        StatFormUpdateResult knowRes = service.applyMissionStatAndFormGrowth(
                TENANT_ID, STUDENT_ID, Map.of("INT", 1.0), "EASY", 1.0, false, 1.0, day0.plusDays(10)
        );
        assertEquals(decayedStrForm, knowRes.activeForm().buckets().get("STR").value());
    }

    @Test
    void recentClaimsAreReturnedByProfileStats() {
        GameRewardLedger claim = new GameRewardLedger();
        claim.setId(UUID.randomUUID());
        claim.setTenantId(TENANT_ID);
        claim.setStudentId(STUDENT_ID);
        claim.setEntryType(GameRewardLedger.ENTRY_REWARD_CLAIM);
        claim.setOperationKey("MISSION:123:PHY_1:0");
        claim.setReason("MISSION_PHYSICAL");
        claim.setDeltaAmount(50);
        claim.setExpAmount(25);
        claim.setCreatedAt(Instant.now());

        lenient().when(rewardLedgerRepository.findTop20ByTenantIdAndStudentIdAndEntryTypeOrderByCreatedAtDesc(
                        TENANT_ID, STUDENT_ID, GameRewardLedger.ENTRY_REWARD_CLAIM))
                .thenReturn(List.of(claim));

        GetCharacterStatsAndFormResponse response = service.getCharacterStatsAndForm(TENANT_ID, STUDENT_ID);
        assertEquals(1, response.recentClaims().size());
        assertEquals("MISSION:123:PHY_1:0", response.recentClaims().get(0).businessKey());
    }
}
