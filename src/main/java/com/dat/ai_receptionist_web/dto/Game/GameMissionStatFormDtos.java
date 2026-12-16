package com.dat.ai_receptionist_web.dto.Game;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GameMissionStatFormDtos {
    private GameMissionStatFormDtos() {}

    public enum StatAxis {
        STR, END, SPD, REF, ACC, INT
    }

    public record CharacterStatGrowthDto(
            UUID studentId,
            Map<String, Double> axes,
            double dailyStatPointsUsed,
            double dailyStatPointsCap,
            int revision,
            String updatedAt
    ) {}

    public record FormBucketDto(
            String axis,
            double value,
            String lastQualifiedDate,
            String lastDecayDate
    ) {}

    public record ActiveFormDto(
            UUID studentId,
            Map<String, FormBucketDto> buckets,
            double unifiedForm,
            List<String> restFreezeDates,
            Map<String, Double> effectiveCombatMultipliers
    ) {}

    public record RewardClaimDto(
            UUID claimId,
            String businessKey,
            String source,
            int coinsDelta,
            int expDelta,
            Map<String, Double> statDeltas,
            double formDelta,
            String createdAt
    ) {}

    public record StatFormUpdateResult(
            Map<String, Double> statDeltas,
            double formDelta,
            CharacterStatGrowthDto stats,
            ActiveFormDto activeForm
    ) {}

    public record AttendanceFormOutcome(
            double formDelta,
            ActiveFormDto activeForm
    ) {}
}
