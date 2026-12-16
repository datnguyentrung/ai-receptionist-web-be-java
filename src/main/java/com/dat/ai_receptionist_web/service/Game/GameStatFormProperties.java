package com.dat.ai_receptionist_web.service.Game;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Externalized [ĐỀ XUẤT] / [KIỂM CHỨNG] parameters for 6-axis character progression
 * and Active Form decay/recovery. Never hardcode unapproved thresholds as final policy.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "taeklink.game.stat-form")
public class GameStatFormProperties {
    private double dailyStatPointsCap = 6.0;

    private double baseStatPointsEasy = 2.0;
    private double baseStatPointsMedium = 3.0;
    private double baseStatPointsHard = 4.0;

    private double qualityBonusMaxEasy = 1.0;
    private double qualityBonusMaxMedium = 1.0;
    private double qualityBonusMaxHard = 2.0;

    private double formFloor = 50.0;
    private int graceDays = 2;
    private double decayBaseStep = 2.0;

    private double formRecoveryEasy = 5.0;
    private double formRecoveryMedium = 8.0;
    private double formRecoveryHard = 12.0;
    private double qualityFormBonusMax = 5.0;
    private double attendanceFormBoost = 5.0;

    private boolean coachRestOverrideEnabled = true;

    private double formWeightBaseline = 0.8;
    private double formWeightActive = 0.2;
}
