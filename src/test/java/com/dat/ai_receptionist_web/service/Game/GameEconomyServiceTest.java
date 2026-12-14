package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameStaminaState;
import com.dat.ai_receptionist_web.service.Game.engine.GameFormulaMath;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GameEconomyServiceTest {

    @Test
    void lazyStaminaRegenExactAnchorMathT17() {
        GameCatalogService cat = new GameCatalogService(new ObjectMapper());
        cat.loadAll();
        GameProfileEconomyService svc = new GameProfileEconomyService(
                cat, null, null, null, null, null, null, null, null, null, null, new ObjectMapper());

        GameStaminaState st = new GameStaminaState();
        st.setSavedStamina(60);
        st.setAnchorEpochSec(1000L);

        // 60 minutes = 3600s -> +10 ST => 70 ST, anchor advances by 3600s
        int after = svc.recomputeLazyStamina(st, 1000L + 3600L);
        assertEquals(70, after);
        assertEquals(4600L, st.getAnchorEpochSec());

        // Capped at 100
        int capped = svc.recomputeLazyStamina(st, 1000L + 360000L);
        assertEquals(100, capped);
    }

    @Test
    void equipmentUpgradeAndBreakthroughCostsMatchGddT21() {
        assertEquals(12, GameFormulaMath.equipmentUpgradeCostG(1, 1));
        assertEquals(108, GameFormulaMath.equipmentUpgradeCostG(9, 1));
        assertEquals(150, GameFormulaMath.equipmentBreakthroughCostG(1));
        assertEquals(3, GameFormulaMath.equipmentBreakthroughCostJ(1));
        assertEquals(1050, GameFormulaMath.equipmentBreakthroughCostG(7));
        assertEquals(21, GameFormulaMath.equipmentBreakthroughCostJ(7));
    }

    @Test
    void commanderBaseStatsMatchBaselineAndScoreB() {
        // Baseline (null -> 20)
        assertEquals(650, GameFormulaMath.commanderBaseHp(20));
        assertEquals(18000, GameFormulaMath.commanderBaseAtkCenti(20));
        assertEquals(4200, GameFormulaMath.commanderBaseDefCenti(20));
        assertEquals(4500, GameFormulaMath.commanderBaseSpdCenti(20));

        // Score s=60 -> ATK 300.00
        assertEquals(30000, GameFormulaMath.commanderBaseAtkCenti(60));
    }

    @Test
    void accountProgressionLevelAndCapMath() {
        assertEquals(100, GameAccountProgression.xpRequiredForNextLevel(1));
        assertEquals(125, GameAccountProgression.xpRequiredForNextLevel(2));
        assertEquals(1300, GameAccountProgression.xpRequiredForNextLevel(49));
        assertEquals(0, GameAccountProgression.xpRequiredForNextLevel(50));

        assertEquals(1, GameAccountProgression.levelForTotalXp(0));
        assertEquals(1, GameAccountProgression.levelForTotalXp(99));
        assertEquals(2, GameAccountProgression.levelForTotalXp(100));
        assertEquals(2, GameAccountProgression.levelForTotalXp(224));
        assertEquals(3, GameAccountProgression.levelForTotalXp(225));
        assertEquals(50, GameAccountProgression.levelForTotalXp(1_000_000));
    }
}
