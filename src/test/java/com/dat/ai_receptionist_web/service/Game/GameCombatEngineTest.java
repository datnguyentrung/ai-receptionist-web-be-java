package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.service.Game.engine.GameCombatEngine;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatModels.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameFormulaMath;
import com.dat.ai_receptionist_web.service.Game.engine.HmacDeterministicRng;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class GameCombatEngineTest {
    private GameCatalogService catalog;
    private GameCombatEngine engine;

    @BeforeEach
    void setup() {
        catalog = new GameCatalogService(new ObjectMapper());
        catalog.loadAll();
        engine = new GameCombatEngine(catalog);
    }

    private BattleSnapshot createWorkedExampleSnapshot() {
        // GDD V6.0 Ch.09 Worked Example: s=v=f=e=t=k=20
        CombatUnit h02 = CombatUnit.builder().slot(0).unitId("H02").visualId("H02").name("Thiết Sơn")
                .isPlayer(true).isCommander(false).row("FRONT").hp(850).hpMax(850)
                .baseAtkCenti(2520).baseDefCenti(6500).baseSpdCenti(3000)
                .baseCritBp(0).baseEvadeBp(0).cardHealFactorBp(10000).alive(true)
                .passiveKey("H02_FRONT_DR15_GUARD_LINK").build();
        CombatUnit ch = CombatUnit.builder().slot(1).unitId("CH").visualId("P01").name("Chỉ huy")
                .isPlayer(true).isCommander(true).row("FRONT").hp(650).hpMax(650)
                .baseAtkCenti(18000).baseDefCenti(4200).baseSpdCenti(4500)
                .baseCritBp(0).baseEvadeBp(0).cardHealFactorBp(10000).alive(true).build();
        CombatUnit h01 = CombatUnit.builder().slot(2).unitId("H01").visualId("H01").name("Minh Phong")
                .isPlayer(true).isCommander(false).row("BACK").hp(520).hpMax(520)
                .baseAtkCenti(2908).baseDefCenti(3000).baseSpdCenti(6500)
                .baseCritBp(0).baseEvadeBp(0).cardHealFactorBp(10000).alive(true)
                .passiveKey("H01_BASIC_DMG_15").build();
        CombatUnit h03 = CombatUnit.builder().slot(3).unitId("H03").visualId("H03").name("Thanh Vân")
                .isPlayer(true).isCommander(false).row("BACK").hp(580).hpMax(580)
                .baseAtkCenti(2592).baseDefCenti(4000).baseSpdCenti(4800)
                .baseCritBp(0).baseEvadeBp(0).cardHealFactorBp(10000).alive(true)
                .passiveKey("H03_END_ROUND_HEAL_4").build();
        CombatUnit boss = CombatUnit.builder().slot(99).unitId("S01").visualId("S01").name("Mầm Gió")
                .isPlayer(false).isCommander(false).row("ENEMY").hp(1000).hpMax(1000)
                .baseAtkCenti(12000).baseDefCenti(5000).baseSpdCenti(0)
                .baseCritBp(0).baseEvadeBp(0).alive(true).build();

        List<String> deck = new ArrayList<>();
        for (int i = 1; i <= 12; i++) deck.add(String.format("C%02d", i));

        return BattleSnapshot.builder()
                .battleId("test-battle-1")
                .mode("CAMPAIGN")
                .difficulty("STANDARD")
                .phase(BattlePhase.PLAN)
                .outcome(BattleOutcome.NONE)
                .round(1)
                .maxRounds(15)
                .energyNl(3)
                .roundEnergyMax(3)
                .rerollsRemaining(1)
                .units(new ArrayList<>(List.of(h02, ch, h01, h03, boss)))
                .deckCardIds(deck)
                .cardLevels(new HashMap<>())
                .cooldowns(new HashMap<>())
                .previousHandCardIds(new ArrayList<>())
                .hand(new ArrayList<>(List.of(
                        HandSlot.builder().handSlotId("HS_1_0").cardId("C01").costNl(1).level(1).build(),
                        HandSlot.builder().handSlotId("HS_1_1").cardId("C04").costNl(1).level(1).build(),
                        HandSlot.builder().handSlotId("HS_1_2").cardId("C05").costNl(2).level(1).build()
                )))
                .plan(new ArrayList<>())
                .enemyIntent(EnemyIntent.builder().patternId("A").actionType("SINGLE").multBp(10000).targetRule("FRONT_LOW").targetSlot(0).build())
                .stateVersion(1)
                .lastSeq(0)
                .rngCursor(0)
                .catalogVersion("6.0.0")
                .usedCardIds(new HashSet<>())
                .build();
    }

    @Test
    void workedExampleMathMatchesGddV6() {
        BattleSnapshot snap = createWorkedExampleSnapshot();
        HmacDeterministicRng rng = HmacDeterministicRng.fromHexSeed("fixed-test-seed", 0);

        // Select C01 for CH (slot 1) and C04 for H02 (slot 0)
        assertTrue(engine.selectCard(snap, "HS_1_0", 1, 99).isAccepted());
        assertTrue(engine.selectCard(snap, "HS_1_1", 0, 0).isAccepted());

        EngineStepResult res = engine.lockAndResolveRound(snap, rng);
        assertTrue(res.isAccepted());

        CombatUnit boss = snap.getUnits().stream().filter(u -> !u.isPlayer()).findFirst().orElseThrow();
        // Boss HP: 1000 - 22 (H01) - 17 (H03) - 144 (CH C01) = 817
        assertEquals(817, boss.getHp());

        CombatUnit h02 = snap.getUnits().stream().filter(u -> u.getSlot() == 0).findFirst().orElseThrow();
        // H02 took 61 dmg into 127 shield -> HP still 850
        assertEquals(850, h02.getHp());
    }

    @Test
    void simultaneousCommanderAndBossKoIsWinPve() {
        BattleSnapshot snap = createWorkedExampleSnapshot();
        CombatUnit ch = snap.getUnits().stream().filter(CombatUnit::isCommander).findFirst().orElseThrow();
        CombatUnit boss = snap.getUnits().stream().filter(u -> !u.isPlayer()).findFirst().orElseThrow();
        ch.setHp(1);
        boss.setHp(1);
        // Boss has C08-like lethal or H01 kills boss; test boss death first
        HmacDeterministicRng rng = HmacDeterministicRng.fromHexSeed("seed-2", 0);
        EngineStepResult res = engine.lockAndResolveRound(snap, rng);
        assertTrue(res.isAccepted());
        assertEquals(BattlePhase.TERMINAL, snap.getPhase());
        assertEquals(BattleOutcome.WIN, snap.getOutcome());
    }

    @Test
    void deterministicHmacReplayProducesIdenticalSnapshots() {
        BattleSnapshot s1 = createWorkedExampleSnapshot();
        BattleSnapshot s2 = createWorkedExampleSnapshot();
        HmacDeterministicRng r1 = HmacDeterministicRng.fromHexSeed("deterministic-key", 0);
        HmacDeterministicRng r2 = HmacDeterministicRng.fromHexSeed("deterministic-key", 0);

        engine.selectCard(s1, "HS_1_0", 1, 99);
        engine.selectCard(s2, "HS_1_0", 1, 99);

        EngineStepResult res1 = engine.lockAndResolveRound(s1, r1);
        EngineStepResult res2 = engine.lockAndResolveRound(s2, r2);

        assertEquals(res1.getEvents().size(), res2.getEvents().size());
        assertEquals(s1.getRngCursor(), s2.getRngCursor());
        assertEquals(s1.getUnits().get(4).getHp(), s2.getUnits().get(4).getHp());
    }

    @Test
    void equipmentRateIsStrictlyMonotonicAcross70Levels() {
        int prev = 0;
        for (int r = 1; r <= 7; r++) {
            for (int l = 1; l <= 10; l++) {
                int rate = GameFormulaMath.equipmentRateBp(r, l);
                assertTrue(rate > prev);
                prev = rate;
            }
        }
        assertEquals(1990, prev); // Red Lv10 = 19.90%
    }
}
