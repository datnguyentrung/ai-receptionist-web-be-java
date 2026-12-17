package com.dat.ai_receptionist_web.dto.Game;

import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.CharacterStatGrowthDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.RewardClaimDto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GameMissionDtos {
    private GameMissionDtos() {}

    public record ExperimentalFeatureFlags(
            boolean aiCameraEnabled,
            boolean pilotConservativeCapsEnabled,
            Map<String, Boolean> experimentalParams
    ) {}

    public record RewardEntitlementDto(
            UUID entitlementId,
            UUID dailyAssignmentId,
            String slotId,
            int entitlementIndex,
            String source,
            String status,
            UUID unlockProofId,
            UUID reservedAttemptId,
            UUID consumedAttemptId
    ) {}

    public record DifficultyTargetDto(
            Integer targetCount,
            Integer timeLimitSec
    ) {}

    public record DailyMissionSlotDto(
            UUID dailyAssignmentId,
            String slotId,
            String slotType,
            String templateId,
            int templateVersion,
            String playableDifficulty,
            String unlockedDifficultyMax,
            String state,
            Instant firstCompletedAt,
            List<RewardEntitlementDto> entitlements,
            boolean eligible,
            String ineligibleReason,
            String fallbackTemplateId,
            String title,
            String body,
            Map<String, DifficultyTargetDto> difficultyProfiles
    ) {}

    public record DailyMissionAssignmentDto(
            int revision,
            UUID tenantId,
            UUID studentId,
            String businessDate,
            boolean swapUsed,
            int standardCompletedCount,
            List<Integer> milestonesClaimed,
            List<DailyMissionSlotDto> slots
    ) {}

    public record PracticeQuotaDto(
            String businessDate,
            String slotId,
            int maxRewardedCompletions,
            int completedRewardedCount,
            int freeEntitlementsRemaining,
            int unlockableEntitlementsRemaining,
            Integer nextUnlockEntitlementIndex,
            int dailyDurationUsedSec,
            int dailyDurationCapSec,
            boolean quotaExhausted
    ) {}

    public record GetDailyMissionsResponse(
            DailyMissionAssignmentDto assignment,
            Map<String, PracticeQuotaDto> quotasBySlot,
            ActiveFormDto activeForm,
            ExperimentalFeatureFlags flags
    ) {}

    public record SwapDailySlotRequest(
            UUID dailyAssignmentId,
            String slotId,
            String idempotencyKey
    ) {}

    public record SwapDailySlotResponse(
            DailyMissionAssignmentDto assignment,
            DailyMissionSlotDto swappedSlot
    ) {}

    public record AttemptLeaseDto(
            String leaseToken,
            String deviceId,
            int ttlSeconds,
            Instant expiresAt,
            int revision
    ) {}

    public record ChallengeConfigDto(
            String mode,
            String motionId,
            int targetCount,
            int maxDurationSec,
            Integer cueWindowMs,
            Integer interCueDelayMs,
            Integer cadenceBpm,
            Integer missLimit,
            Integer comboTarget,
            Double targetZone,
            String sidePolicy,
            String algorithmVersion
    ) {}

    public record MissionAttemptDto(
            UUID attemptId,
            UUID dailyAssignmentId,
            String slotId,
            int entitlementIndex,
            String templateId,
            int templateVersion,
            String difficulty,
            String challengeMode,
            String motionId,
            String algorithmVersion,
            String status,
            AttemptLeaseDto lease,
            Instant startedAt,
            Instant submittedAt,
            long accountedElapsedMs,
            int retryCount
    ) {}

    public record StartMissionAttemptRequest(
            UUID dailyAssignmentId,
            String slotId,
            int entitlementIndex,
            String difficulty,
            String deviceId,
            int expectedRevision,
            String idempotencyKey
    ) {}

    public record StartMissionAttemptResponse(
            MissionAttemptDto attempt,
            ChallengeConfigDto challengeConfig,
            RewardEntitlementDto entitlement
    ) {}

    public record AttemptLeaseConflictError(
            String code,
            int httpStatus,
            UUID activeAttemptId,
            String activeDeviceId,
            Instant leaseExpiresAt
    ) {}

    public record GetActiveAttemptResponse(
            MissionAttemptDto attempt,
            ChallengeConfigDto challengeConfig
    ) {}

    public record HeartbeatMissionAttemptRequest(
            String leaseToken,
            String deviceId,
            long clientElapsedMs
    ) {}

    public record HeartbeatMissionAttemptResponse(
            UUID attemptId,
            AttemptLeaseDto lease,
            long accountedElapsedMs,
            boolean serverExpired
    ) {}

    public record MotionEventsSummaryDto(
            int totalEvents,
            int hitCount,
            int missCount,
            int invalidCount,
            int unscorableCount,
            double avgQualityScore,
            Double avgLatencyMs
    ) {}

    public record FinishMissionAttemptRequest(
            String leaseToken,
            String deviceId,
            String algorithmVersion,
            int validCount,
            int missCount,
            int maxCombo,
            double qualityFactor,
            long clientElapsedMs,
            MotionEventsSummaryDto eventsSummary,
            String idempotencyKey
    ) {}

    public record RewardBreakdownDto(
            int coins,
            int exp,
            Map<String, Double> statDeltas,
            double formDelta
    ) {}

    public record MissionResultDto(
            UUID attemptId,
            boolean passed,
            int validCount,
            int missCount,
            int maxCombo,
            double qualityFactor,
            String verificationReason,
            UUID rewardClaimId,
            RewardBreakdownDto rewards,
            List<Integer> milestonesTriggered,
            String nextUnlockedDifficulty
    ) {}

    public record FinishMissionAttemptResponse(
            MissionAttemptDto attempt,
            MissionResultDto result,
            PracticeQuotaDto updatedQuota,
            CharacterStatGrowthDto updatedStats,
            ActiveFormDto updatedForm
    ) {}

    public record RetryMissionAttemptRequest(
            String leaseToken,
            String deviceId,
            String reason,
            long clientElapsedMs
    ) {}

    public record RetryMissionAttemptResponse(
            MissionAttemptDto attempt
    ) {}

    public record CancelMissionAttemptRequest(
            String leaseToken,
            String deviceId,
            String reason,
            long clientElapsedMs
    ) {}

    public record CancelMissionAttemptResponse(
            UUID attemptId,
            String status,
            long accountedElapsedMs,
            boolean entitlementReleased
    ) {}

    public record ExpireMissionAttemptRequest(
            UUID attemptId,
            String deviceId,
            Long clientElapsedMs
    ) {}

    public record ExpireMissionAttemptResponse(
            UUID attemptId,
            String status,
            long accountedElapsedMs,
            boolean entitlementReleased
    ) {}

    public record ConfirmAttendanceRequest(
            UUID studentId,
            UUID classSessionId,
            String note,
            String idempotencyKey
    ) {}

    public record ConfirmAttendanceResponse(
            boolean confirmed,
            RewardClaimDto rewardClaim,
            ActiveFormDto updatedForm
    ) {}

    public record GetCharacterStatsAndFormResponse(
            CharacterStatGrowthDto stats,
            ActiveFormDto activeForm,
            List<RewardClaimDto> recentClaims
    ) {}
}
