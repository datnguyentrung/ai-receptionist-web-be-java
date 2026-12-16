package com.dat.ai_receptionist_web.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Externalizes all [ĐỀ XUẤT] / [KIỂM CHỨNG] V7 Phase 5 economy, cap, and decay parameters
 * so unapproved thresholds are never hardcoded as final production policy.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "taeklink.game.v7.experimental")
public class V7ExperimentalProperties {

    private boolean acceptanceEnabled = false;
    private boolean aiCameraEnabled = true;
    private boolean pilotConservativeCapsEnabled = true;

    private Map<String, Boolean> experimentalParams = defaultExperimentalParams();

    /** [KIỂM CHỨNG] Daily cap on accumulated stat points across all 6 axes. */
    private int dailyStatPointsCap = 12;

    /** [KIỂM CHỨNG] Daily cap on accounted mission duration (seconds). */
    private int dailyDurationCapSec = 600;

    /** [ĐỀ XUẤT] Base stat points by difficulty (EASY/MEDIUM/HARD). */
    private Map<String, Integer> baseStatPointsByDifficulty = new LinkedHashMap<>(Map.of(
            "EASY", 2,
            "MEDIUM", 3,
            "HARD", 4
    ));

    /** [ĐỀ XUẤT] Max quality bonus stat points by difficulty (EASY/MEDIUM/HARD). */
    private Map<String, Integer> qualityBonusMaxByDifficulty = new LinkedHashMap<>(Map.of(
            "EASY", 1,
            "MEDIUM", 1,
            "HARD", 2
    ));

    /** [ĐỀ XUẤT] Default base coins & EXP when template policy omits them. */
    private int defaultBaseCoins = 30;
    private int defaultBaseExp = 40;

    /** [CHỐT] Advanced physical multiplier range [1.5, 2.0]. */
    private double defaultAdvancedMultiplier = 1.5;
    private double minAdvancedMultiplier = 1.5;
    private double maxAdvancedMultiplier = 2.0;

    /** [KIỂM CHỨNG] Daily milestone chest coins & EXP for 2/5, 3/5, 5/5 standard completions. */
    private Map<Integer, Integer> milestoneCoins = new LinkedHashMap<>(Map.of(
            2, 40,
            3, 60,
            5, 100
    ));
    private Map<Integer, Integer> milestoneExp = new LinkedHashMap<>(Map.of(
            2, 50,
            3, 75,
            5, 120
    ));

    /** [KIỂM CHỨNG] Attendance confirmation rewards. */
    private int attendanceCoins = 20;
    private int attendanceExp = 30;
    private int attendanceJ = 1;

    /** [KIỂM CHỨNG] Daily knowledge quiz rewards (PRACTICE/UNLOCK grant 0). */
    private int dailyQuizCoins = 25;
    private int dailyQuizExp = 35;

    /** [ĐỀ XUẤT] Active Form decay schedule (2-day grace, floor 50, accelerating steps). */
    private int formDecayGraceDays = 2;
    private int formDecayFloor = 50;
    private List<Integer> formDecayDailySteps = List.of(2, 4, 6, 8, 10);
    private boolean coachRestOverrideEnabled = true;

    /** Allowed motion engine algorithm versions for server verification. */
    private List<String> allowedAlgorithmVersions = List.of("5.0.1", "5.0.2");

    /** Payload bounds for anti-tamper sanity validation. */
    private int maxValidCountMultiplier = 5;
    private int maxMissCountBound = 500;
    private long maxClientElapsedMsBuffer = 15_000L;

    private static Map<String, Boolean> defaultExperimentalParams() {
        Map<String, Boolean> map = new LinkedHashMap<>();
        map.put("EXP_MOTION_QUALITY_BONUS", true);
        map.put("EXP_DAILY_STAT_CAP", true);
        map.put("EXP_DAILY_DURATION_CAP", true);
        map.put("EXP_ADVANCED_MULTIPLIER", true);
        map.put("EXP_FORM_DECAY_SCHEDULE", true);
        map.put("EXP_FORM_WEIGHTING", true);
        map.put("EXP_COOLDOWN_INT_SPLIT", true);
        map.put("EXP_NON_TRAINING_DAY_POLICY", true);
        map.put("EXP_COACH_REST_FREEZE", true);
        return map;
    }
}
