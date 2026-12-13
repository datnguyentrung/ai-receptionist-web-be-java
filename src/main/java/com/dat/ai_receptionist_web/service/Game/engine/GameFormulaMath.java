package com.dat.ai_receptionist_web.service.Game.engine;

/**
 * Exact GDD V6.0 fixed-point combat & progression math (Ch.04, Ch.06, Ch.07, Ch.09).
 * ATK/DEF/SPD use centi-stats (100 = 1.00). Rates use basis points (10000 = 100.00%).
 */
public final class GameFormulaMath {
    public static final int BASELINE_SCORE = 20;
    public static final int STAT_MOD_CAP_BP = 5000;   // +-50%
    public static final int ARMOR_PEN_CAP_BP = 8000;  // 80%
    public static final int CRIT_CAP_BP = 5000;       // 50%
    public static final int EVADE_CAP_BP = 3000;      // 30%
    public static final int DR_CAP_BP = 6000;         // 60%
    public static final int SHIELD_CAP_BP = 5000;     // 50% HPmax
    public static final int CRIT_MULT_BP = 15000;     // 1.5x

    private GameFormulaMath() {}

    public static int effectiveScore(Integer confirmedScoreB) {
        if (confirmedScoreB == null) return BASELINE_SCORE;
        return Math.max(BASELINE_SCORE, Math.min(100, confirmedScoreB));
    }

    public static int commanderBaseHp(int e) {
        return 550 + 5 * effectiveScore(e);
    }

    /** Returns centi-ATK (e.g., 180.00 -> 18000). */
    public static long commanderBaseAtkCenti(int s) {
        return (120L + 3L * effectiveScore(s)) * 100L;
    }

    public static long commanderBaseDefCenti(int k) {
        return (30L + (long) Math.floor(0.6 * effectiveScore(k))) * 100L;
    }

    public static long commanderBaseSpdCenti(int v) {
        return (35L + (long) Math.floor(0.5 * effectiveScore(v))) * 100L;
    }

    public static int commanderBaseCritBp(int t) {
        return 500 + 12 * effectiveScore(t);
    }

    public static int commanderBaseEvadeBp(int f) {
        return 200 + 10 * effectiveScore(f);
    }

    /** Equipment RateBP = 400 + 235*(r-1) + 20*(l-1). */
    public static int equipmentRateBp(int rarityRank, int level) {
        return 400 + 235 * (rarityRank - 1) + 20 * (level - 1);
    }

    public static long equipmentBonusCenti(long baseStatCenti, int rarityRank, int level, int weightBp) {
        long rateBp = equipmentRateBp(rarityRank, level);
        return (baseStatCenti * rateBp * weightBp) / 100_000_000L;
    }

    public static int equipmentUpgradeCostG(int level, int rarityRank) {
        return 12 * level * rarityRank;
    }

    public static int equipmentBreakthroughCostG(int rarityRank) {
        return 150 * rarityRank;
    }

    public static int equipmentBreakthroughCostJ(int rarityRank) {
        return 3 * rarityRank;
    }

    /** Companion ATK = CommanderBaseATK * [0.14 + 0.0008*(atkWeight - 55) + 0.002*(level - 1)]. */
    public static long companionAtkCenti(long commanderBaseAtkCenti, int atkWeight, int level) {
        long bp = 1400L + 8L * (atkWeight - 55) + 20L * (level - 1);
        return (commanderBaseAtkCenti * bp) / 10000L;
    }

    public static int companionUpgradeCostG(int currentLevel) {
        return 140 + 60 * (currentLevel - 1);
    }

    public static int cardLevelFactorBp(int cardLevel) {
        return 10000 + 500 * (cardLevel - 1);
    }

    public static int cardUpgradeCostG(int currentLevel, int rarityRank) {
        return 180 * currentLevel * rarityRank;
    }

    public static int cardUpgradeCostFragments(int currentLevel) {
        return 2 * currentLevel;
    }

    /** Compute effective centi-stat with buff/debuff capped at +-50%. */
    public static long applyStatModifiersCenti(long baseCenti, int buffBp, int debuffBp) {
        int netBp = Math.max(-STAT_MOD_CAP_BP, Math.min(STAT_MOD_CAP_BP, buffBp - debuffBp));
        return (baseCenti * (10000L + netBp)) / 10000L;
    }

    /** Compute raw integer damage per GDD V6.0 Ch.09. */
    public static int computeDamage(
            long effectiveAtkCenti,
            int multBp,
            long effectiveDefCenti,
            int armorPenBp,
            boolean isCrit,
            int drBp
    ) {
        int clampedPen = Math.max(0, Math.min(ARMOR_PEN_CAP_BP, armorPenBp));
        long defAfterPenCenti = (effectiveDefCenti * (10000L - clampedPen)) / 10000L;
        int clampedDr = Math.max(0, Math.min(DR_CAP_BP, drBp));

        // effectiveAtk (centi) * multBp / 10000 * 100 / (100 + defAfterPen) * crit * (1 - dr)
        // Using double-free integer arithmetic scaled carefully:
        double atk = effectiveAtkCenti / 100.0;
        double def = defAfterPenCenti / 100.0;
        double mult = multBp / 10000.0;
        double crit = isCrit ? 1.5 : 1.0;
        double dr = 1.0 - (clampedDr / 10000.0);
        int raw = (int) Math.floor(atk * mult * (100.0 / (100.0 + def)) * crit * dr);
        return Math.max(1, raw);
    }

    public static int computeHeal(int hpMax, int ratioBp, int cardLevel, int casterHealFactorBp) {
        long val = (long) hpMax * ratioBp * cardLevelFactorBp(cardLevel) * casterHealFactorBp;
        return (int) (val / 1_000_000_000_000L);
    }

    public static int computeShield(int hpMax, int ratioBp, int cardLevel) {
        long val = (long) hpMax * ratioBp * cardLevelFactorBp(cardLevel);
        return (int) (val / 100_000_000L);
    }
}
