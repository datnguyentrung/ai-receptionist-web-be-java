package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7RewardClaim;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentDifficultyUnlock;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.AttendanceFormOutcome;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.RewardClaimDto;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.QuizRewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7RewardClaimRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentDifficultyUnlockRepository;
import com.dat.ai_receptionist_web.service.Game.GameProfileEconomyService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class V7MissionRewardService implements V7DailyQuizRewardDelegate, V7MissionRewardDelegate {

    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<Integer> DAILY_MILESTONES = List.of(2, 3, 5);

    private final GameMissionAttemptRepository attemptRepository;
    private final GameMissionAssignmentRepository assignmentRepository;
    private final GameV7DailySlotRepository dailySlotRepository;
    private final GameV7MissionEntitlementRepository entitlementRepository;
    private final GameV7MissionTemplateRepository templateRepository;
    private final GameV7RewardClaimRepository rewardClaimRepository;
    private final GameV7StudentDifficultyUnlockRepository difficultyUnlockRepository;
    private final GameProfileEconomyService economyService;
    private final V7CharacterStatFormService statFormService;
    private final V7ExperimentalFeatureFlagsService flagsService;
    private final ObjectMapper objectMapper;

    /**
     * Authoritative verification + atomic single-transaction reward settlement for physical mission attempts.
     */
    @Override
    @Transactional
    public FinishMissionAttemptResponse verifyAndRewardAttempt(
            UUID tenantId,
            UUID studentId,
            UUID attemptId,
            FinishMissionAttemptRequest req
    ) {
        if (req == null || req.idempotencyKey() == null || req.idempotencyKey().isBlank()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Missing idempotencyKey.");
        }

        GameMissionAttempt attempt = attemptRepository.findByIdAndTenantIdAndStudentId(attemptId, tenantId, studentId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Mission attempt not found."));

        GameMissionAssignment assignment = assignmentRepository.findById(attempt.getAssignmentId())
                .filter(a -> a.getTenantId().equals(tenantId) && a.getStudentId().equals(studentId))
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily assignment not found."));

        GameV7DailySlot slot = dailySlotRepository.findByDailyAssignmentIdAndSlotId(assignment.getId(), attempt.getSlotId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily mission slot not found."));

        // Idempotent replay check
        if ("VERIFIED".equals(attempt.getStatus()) && req.idempotencyKey().equals(attempt.getIdempotencyKey())) {
            return buildReplayResponse(tenantId, studentId, attempt, assignment, slot);
        }

        if (!"CREATED".equals(attempt.getStatus()) && !"ACTIVE".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Attempt is in terminal status: " + attempt.getStatus());
        }

        // Lease & device verification
        if (attempt.getLeaseToken() == null || !attempt.getLeaseToken().equals(req.leaseToken())
                || attempt.getDeviceId() == null || !attempt.getDeviceId().equals(req.deviceId())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid leaseToken or deviceId.");
        }

        Instant now = Instant.now();
        LocalDate todayVn = LocalDate.now(VN_ZONE);
        LocalDate assignmentDate = assignment.getBusinessDate() != null
                ? assignment.getBusinessDate()
                : assignment.getLocalDate();

        GameV7MissionEntitlement entitlement = entitlementRepository
                .findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                        assignment.getId(), attempt.getSlotId(), attempt.getEntitlementIndex())
                .orElseThrow(() -> new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Entitlement not found."));

        if (!"RESERVED".equals(entitlement.getStatus()) || !attempt.getId().equals(entitlement.getReservedAttemptId())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Entitlement is not reserved for this attempt.");
        }

        if (attempt.getLeaseExpiresAt() != null && attempt.getLeaseExpiresAt().isBefore(now)) {
            releaseEntitlement(entitlement);
            attempt.setStatus("EXPIRED");
            attempt.setOutcome("EXPIRED");
            attempt.setVerificationReason("LEASE_EXPIRED");
            attemptRepository.save(attempt);
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Attempt lease expired.");
        }

        if (!todayVn.equals(assignmentDate)) {
            releaseEntitlement(entitlement);
            attempt.setStatus("EXPIRED");
            attempt.setOutcome("EXPIRED");
            attempt.setVerificationReason("BUSINESS_DATE_ROLLOVER");
            attemptRepository.save(attempt);
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Assignment businessDate is no longer active.");
        }

        // Template & version verification
        GameV7MissionTemplate template = templateRepository
                .findByTemplateIdAndVersionForTenant(tenantId, attempt.getTemplateId(), attempt.getTemplateVersion())
                .stream()
                .findFirst()
                .orElseThrow(() -> new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Mission template not found."));

        if (!flagsService.allowsTemplate(template) || !"AI_CAMERA".equals(template.getVerificationKind()) || !slot.isEligible()
                || slot.getTemplateVersion() != attempt.getTemplateVersion()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Template or slot is not eligible.");
        }

        if (!flagsService.isAllowedAlgorithmVersion(req.algorithmVersion())
                || (attempt.getAlgorithmVersion() != null
                && !attempt.getAlgorithmVersion().equals(req.algorithmVersion()))) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Unsupported or mismatched algorithmVersion.");
        }

        // Parse difficulty profile & bounds
        JsonNode diffProfile = parseDifficultyProfile(template, attempt.getDifficulty());
        int targetCount = Math.max(1, diffProfile.path("targetCount").asInt(10));
        int maxDurationSec = Math.max(10, diffProfile.path("maxDurationSec").asInt(30));
        Integer missLimit = diffProfile.hasNonNull("missLimit")
                ? Integer.valueOf(diffProfile.get("missLimit").asInt())
                : ("SURVIVAL".equals(attempt.getChallengeMode()) ? Integer.valueOf(3) : null);

        validatePayloadBounds(req, targetCount, maxDurationSec);

        double sanitizedQuality = sanitizeQualityFactor(req.qualityFactor(), req.eventsSummary());
        long accountedDeltaMs = computeBoundedElapsedMs(attempt.getStartedAt(), now, req.clientElapsedMs(), maxDurationSec);
        attempt.setAccountedElapsedMs(Math.max(attempt.getAccountedElapsedMs(), accountedDeltaMs));
        attempt.setSubmittedAt(now);
        attempt.setFinishedAt(now);
        attempt.setValidCount(req.validCount());
        attempt.setValidReps(req.validCount());
        attempt.setMissCount(req.missCount());
        attempt.setMaxCombo(req.maxCombo());
        attempt.setQualityFactor(sanitizedQuality);
        attempt.setIdempotencyKey(req.idempotencyKey());
        attempt.setEventsSummaryJson(toJson(req.eventsSummary()));

        int addedSec = (int) Math.ceil(accountedDeltaMs / 1000.0);
        assignment.setDailyDurationUsedSec(assignment.getDailyDurationUsedSec() + Math.max(0, addedSec));

        // Check unscorable / failed outcomes (release entitlement, do NOT grant rewards)
        boolean unscorable = req.eventsSummary() != null
                && req.eventsSummary().unscorableCount() > 0
                && req.validCount() == 0
                && req.eventsSummary().hitCount() == 0;

        if (unscorable) {
            return settleNonPassing(tenantId, studentId, attempt, assignment, slot, entitlement,
                    "UNSCORABLE", "TRACKING_LOST", sanitizedQuality);
        }
        if (req.validCount() < targetCount) {
            return settleNonPassing(tenantId, studentId, attempt, assignment, slot, entitlement,
                    "REJECTED", "INSUFFICIENT_REPS", sanitizedQuality);
        }
        if (missLimit != null && req.missCount() > missLimit) {
            return settleNonPassing(tenantId, studentId, attempt, assignment, slot, entitlement,
                    "REJECTED", "MISS_LIMIT_EXCEEDED", sanitizedQuality);
        }

        // === PASSING ATTEMPT: Atomic Single DB Transaction ===
        // (1) Confirm result & consume entitlement (RESERVED -> CONSUMED)
        attempt.setStatus("VERIFIED");
        attempt.setOutcome("PASSED");
        attempt.setVerificationReason("TARGET_MET");
        attempt.setRevision(attempt.getRevision() + 1);

        entitlement.setStatus("CONSUMED");
        entitlement.setConsumedAttemptId(attempt.getId());
        entitlement.setReservedAttemptId(null);
        entitlement.setUpdatedAt(now);
        entitlementRepository.save(entitlement);

        // Compute authoritative rewards (exceeding targetCount gives 0 extra reward)
        boolean isAdvancedPhysical = "ADV_PHYSICAL".equals(slot.getSlotType()) || "ADVANCED".equals(template.getTier());
        double advMult = isAdvancedPhysical ? resolveAdvancedMultiplier(template) : 1.0;

        RewardPolicyValues policy = parseRewardPolicy(template);
        int coins = (int) Math.round(policy.baseCoins() * advMult);
        int exp = (int) Math.round(policy.baseExp() * advMult);

        // (2) Insert reward claim via PostgreSQL INSERT ... ON CONFLICT DO NOTHING
        String businessKey = "MISSION:" + assignment.getId() + ":" + slot.getSlotId() + ":" + attempt.getEntitlementIndex();
        UUID claimId = UUID.randomUUID();
        int claimInserted = rewardClaimRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                null,
                businessKey,
                "MISSION_PHYSICAL",
                coins,
                exp,
                now
        );

        if (claimInserted == 0) {
            attemptRepository.save(attempt);
            assignmentRepository.save(assignment);
            return buildReplayResponse(tenantId, studentId, attempt, assignment, slot);
        }

        attempt.setRewardClaimId(claimId);
        attemptRepository.save(attempt);

        // (3) Update game_wallet & game_wallet_ledger (also using ON CONFLICT DO NOTHING)
        if (coins > 0) {
            economyService.applyLedgerMutation(studentId, "G", coins, "MISSION_PHYSICAL", businessKey);
        }
        // (4) Update EXP / level
        if (exp > 0) {
            economyService.grantAccountXp(studentId, exp);
        }

        // (5) Call @be-stats service to update 6 character stats & Active Form
        Map<String, Double> statWeights = parseStatWeights(template.getStatWeightsJson());
        StatFormUpdateResult statResult = statFormService.applyMissionStatAndFormGrowth(
                tenantId,
                studentId,
                statWeights,
                attempt.getDifficulty(),
                sanitizedQuality,
                true,
                advMult,
                todayVn
        );

        // (6) Update daily milestones (2/5, 3/5, 5/5) for first completion of STD_* slots only
        List<Integer> milestonesTriggered = applyFirstCompletionAndMilestones(
                tenantId, studentId, assignment, slot, todayVn, now);

        // (7) Unlock next difficulty tier (EASY -> MEDIUM -> HARD) on verified completion
        String nextUnlocked = unlockNextDifficultyTier(tenantId, studentId, template, slot, attempt.getDifficulty(), now);

        assignmentRepository.save(assignment);
        slot.setState("REWARDED");
        slot.setUpdatedAt(now);
        dailySlotRepository.save(slot);

        MissionResultDto resultDto = new MissionResultDto(
                attempt.getId(),
                true,
                req.validCount(),
                req.missCount(),
                req.maxCombo(),
                sanitizedQuality,
                "TARGET_MET",
                claimId,
                new RewardBreakdownDto(coins, exp, statResult.statDeltas(), statResult.formDelta()),
                milestonesTriggered,
                nextUnlocked
        );

        return new FinishMissionAttemptResponse(
                toAttemptDto(attempt),
                resultDto,
                buildPracticeQuota(assignment, slot),
                statResult.stats(),
                statResult.activeForm()
        );
    }

    /**
     * Called by @be-quiz inside the same DB transaction when a DAILY knowledge quiz passes.
     */
    @Override
    @Transactional
    public QuizRewardClaimDto grantDailyQuizReward(
            UUID tenantId,
            UUID studentId,
            UUID dailyAssignmentId,
            String slotId,
            LocalDate businessDate,
            String idempotencyKey
    ) {
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(VN_ZONE);
        GameMissionAssignment assignment = assignmentRepository.findById(dailyAssignmentId)
                .filter(a -> a.getTenantId().equals(tenantId) && a.getStudentId().equals(studentId))
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily assignment not found."));

        GameV7DailySlot slot = dailySlotRepository.findByDailyAssignmentIdAndSlotId(dailyAssignmentId, slotId)
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily slot not found."));

        GameV7MissionTemplate template = templateRepository
                .findByTemplateIdAndVersionForTenant(tenantId, slot.getTemplateId(), slot.getTemplateVersion())
                .stream()
                .findFirst()
                .orElse(null);

        int coins = template != null ? parseRewardPolicy(template).baseCoins() : flagsService.getDailyQuizCoins();
        int exp = template != null ? parseRewardPolicy(template).baseExp() : flagsService.getDailyQuizExp();

        String businessKey = "MISSION:" + dailyAssignmentId + ":" + slotId + ":0";
        UUID claimId = UUID.randomUUID();
        Instant now = Instant.now();

        int inserted = rewardClaimRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                null,
                businessKey,
                "MISSION_QUIZ",
                coins,
                exp,
                now
        );

        if (inserted == 0) {
            GameV7RewardClaim existing = rewardClaimRepository
                    .findByTenantIdAndStudentIdAndClaimKey(tenantId, studentId, businessKey)
                    .orElseThrow();
            return new QuizRewardClaimDto(
                    existing.getId(),
                    existing.getClaimKey(),
                    existing.getRewardType(),
                    existing.getCoinsAmount(),
                    existing.getExpAmount(),
                    Map.of(),
                    0,
                    existing.getCreatedAt()
            );
        }

        if (coins > 0) {
            economyService.applyLedgerMutation(studentId, "G", coins, "MISSION_QUIZ", businessKey);
        }
        if (exp > 0) {
            economyService.grantAccountXp(studentId, exp);
        }

        // Consume slot entitlement 0 if present
        entitlementRepository.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(dailyAssignmentId, slotId, 0)
                .ifPresent(ent -> {
                    ent.setStatus("CONSUMED");
                    ent.setUpdatedAt(now);
                    entitlementRepository.save(ent);
                });

        // Knowledge missions: isPhysical=false (never auto-restores physical form)
        Map<String, Double> weights = template != null
                ? parseStatWeights(template.getStatWeightsJson())
                : Map.of("INT", 1.0);
        StatFormUpdateResult statResult = statFormService.applyMissionStatAndFormGrowth(
                tenantId, studentId, weights, slot.getPlayableDifficulty(), 1.0, false, 1.0, effectiveDate);

        applyFirstCompletionAndMilestones(tenantId, studentId, assignment, slot, effectiveDate, now);
        assignmentRepository.save(assignment);

        slot.setState("REWARDED");
        slot.setUpdatedAt(now);
        dailySlotRepository.save(slot);

        return new QuizRewardClaimDto(
                claimId,
                businessKey,
                "MISSION_QUIZ",
                coins,
                exp,
                toIntStatDeltas(statResult.statDeltas()),
                (int) Math.round(statResult.formDelta()),
                now
        );
    }

    /**
     * Called by @be-mission on coach-confirmed attendance (/api/v1/game/v7/missions/attendance/confirm).
     */
    @Override
    @Transactional
    public ConfirmAttendanceResponse grantAttendanceReward(
            UUID tenantId,
            UUID studentId,
            UUID classSessionId,
            LocalDate businessDate
    ) {
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(VN_ZONE);
        String businessKey = "ATTENDANCE:" + tenantId + ":" + studentId + ":" + classSessionId;
        int coins = flagsService.getAttendanceCoins();
        int exp = flagsService.getAttendanceExp();
        int attendanceJ = flagsService.getAttendanceJ();
        Instant now = Instant.now();
        UUID claimId = UUID.randomUUID();

        int inserted = rewardClaimRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                null,
                businessKey,
                "ATTENDANCE",
                coins,
                exp,
                now
        );

        if (inserted == 0) {
            GameV7RewardClaim existing = rewardClaimRepository
                    .findByTenantIdAndStudentIdAndClaimKey(tenantId, studentId, businessKey)
                    .orElseThrow();
            ActiveFormDto currentForm = statFormService.getActiveForm(tenantId, studentId, effectiveDate);
            return new ConfirmAttendanceResponse(
                    true,
                    new RewardClaimDto(
                            existing.getId(),
                            existing.getClaimKey(),
                            existing.getRewardType(),
                            existing.getCoinsAmount(),
                            existing.getExpAmount(),
                            Map.of(),
                            0.0,
                            existing.getCreatedAt().toString()
                    ),
                    currentForm
            );
        }

        if (coins > 0) {
            economyService.applyLedgerMutation(studentId, "G", coins, "ATTENDANCE", businessKey);
        }
        if (attendanceJ > 0) {
            economyService.applyLedgerMutation(studentId, "J", attendanceJ, "ATTENDANCE", businessKey);
        }
        if (exp > 0) {
            economyService.grantAccountXp(studentId, exp);
        }

        AttendanceFormOutcome formOutcome = statFormService.applyAttendanceFormBoost(tenantId, studentId, effectiveDate);

        RewardClaimDto claimDto = new RewardClaimDto(
                claimId,
                businessKey,
                "ATTENDANCE",
                coins,
                exp,
                Map.of(),
                formOutcome.formDelta(),
                now.toString()
        );

        return new ConfirmAttendanceResponse(true, claimDto, formOutcome.activeForm());
    }

    // ---- Internal Helpers ----

    private FinishMissionAttemptResponse settleNonPassing(
            UUID tenantId,
            UUID studentId,
            GameMissionAttempt attempt,
            GameMissionAssignment assignment,
            GameV7DailySlot slot,
            GameV7MissionEntitlement entitlement,
            String status,
            String reason,
            double qualityFactor
    ) {
        attempt.setStatus(status);
        attempt.setOutcome(status);
        attempt.setVerificationReason(reason);
        attempt.setRevision(attempt.getRevision() + 1);
        attemptRepository.save(attempt);

        releaseEntitlement(entitlement);
        assignmentRepository.save(assignment);

        GetCharacterStatsAndFormResponse statsAndForm =
                statFormService.getCharacterStatsAndForm(tenantId, studentId);

        MissionResultDto resultDto = new MissionResultDto(
                attempt.getId(),
                false,
                attempt.getValidCount(),
                attempt.getMissCount(),
                attempt.getMaxCombo(),
                qualityFactor,
                reason,
                null,
                new RewardBreakdownDto(0, 0, Map.of(), 0.0),
                List.of(),
                null
        );

        return new FinishMissionAttemptResponse(
                toAttemptDto(attempt),
                resultDto,
                buildPracticeQuota(assignment, slot),
                statsAndForm.stats(),
                statsAndForm.activeForm()
        );
    }

    private void releaseEntitlement(GameV7MissionEntitlement entitlement) {
        entitlement.setStatus("AVAILABLE");
        entitlement.setReservedAttemptId(null);
        entitlement.setUpdatedAt(Instant.now());
        entitlementRepository.save(entitlement);
    }

    private List<Integer> applyFirstCompletionAndMilestones(
            UUID tenantId,
            UUID studentId,
            GameMissionAssignment assignment,
            GameV7DailySlot slot,
            LocalDate businessDate,
            Instant now
    ) {
        if (slot.getSlotType() == null || !slot.getSlotType().startsWith("STD_")) {
            return List.of();
        }
        if (slot.getFirstCompletedAt() == null) {
            slot.setFirstCompletedAt(now);
            assignment.setStandardCompletedCount(assignment.getStandardCompletedCount() + 1);
        }

        List<Integer> claimed = parseIntList(assignment.getMilestonesClaimedJson());
        List<Integer> triggered = new ArrayList<>();

        for (int milestone : DAILY_MILESTONES) {
            if (assignment.getStandardCompletedCount() >= milestone && !claimed.contains(milestone)) {
                String milestoneKey = "MILESTONE:" + tenantId + ":" + studentId + ":" + businessDate + ":" + milestone;
                int mCoins = flagsService.getMilestoneCoins(milestone);
                int mExp = flagsService.getMilestoneExp(milestone);
                int inserted = rewardClaimRepository.insertIgnore(
                        UUID.randomUUID(),
                        tenantId,
                        studentId,
                        null,
                        milestoneKey,
                        "DAILY_MILESTONE",
                        mCoins,
                        mExp,
                        now
                );
                if (inserted > 0) {
                    if (mCoins > 0) {
                        economyService.applyLedgerMutation(studentId, "G", mCoins, "DAILY_MILESTONE", milestoneKey);
                    }
                    if (mExp > 0) {
                        economyService.grantAccountXp(studentId, mExp);
                    }
                    claimed.add(milestone);
                    triggered.add(milestone);
                }
            }
        }

        assignment.setMilestonesClaimedJson(toJson(claimed));
        return triggered;
    }

    private String unlockNextDifficultyTier(
            UUID tenantId,
            UUID studentId,
            GameV7MissionTemplate template,
            GameV7DailySlot slot,
            String completedDifficulty,
            Instant now
    ) {
        String candidateNext = switch (completedDifficulty) {
            case "EASY" -> "MEDIUM";
            case "MEDIUM" -> "HARD";
            default -> null;
        };
        if (candidateNext == null || !supportsDifficulty(template, candidateNext)) {
            return null;
        }

        GameV7StudentDifficultyUnlock unlock = difficultyUnlockRepository
                .findByTenantIdAndStudentIdAndTemplateId(tenantId, studentId, template.getTemplateId())
                .orElseGet(() -> {
                    GameV7StudentDifficultyUnlock u = new GameV7StudentDifficultyUnlock();
                    u.setId(UUID.randomUUID());
                    u.setTenantId(tenantId);
                    u.setStudentId(studentId);
                    u.setTemplateId(template.getTemplateId());
                    u.setUnlockedDifficultyMax("EASY");
                    return u;
                });

        if (difficultyRank(candidateNext) > difficultyRank(unlock.getUnlockedDifficultyMax())) {
            unlock.setUnlockedDifficultyMax(candidateNext);
            unlock.setUpdatedAt(now);
            difficultyUnlockRepository.save(unlock);
            slot.setUnlockedDifficultyMax(candidateNext);
            return candidateNext;
        }
        return null;
    }

    private void validatePayloadBounds(FinishMissionAttemptRequest req, int targetCount, int maxDurationSec) {
        if (req.validCount() < 0 || req.missCount() < 0 || req.maxCombo() < 0
                || req.maxCombo() > req.validCount()
                || req.validCount() > targetCount * flagsService.getMaxValidCountMultiplier()
                || req.missCount() > flagsService.getMaxMissCountBound()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Submission counts exceed bounds.");
        }
        long maxElapsed = maxDurationSec * 1000L + flagsService.getMaxClientElapsedMsBuffer();
        if (req.clientElapsedMs() < 0 || req.clientElapsedMs() > maxElapsed) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Submission duration exceeds bounds.");
        }
        if (req.eventsSummary() != null) {
            MotionEventsSummaryDto s = req.eventsSummary();
            if (s.totalEvents() < 0 || s.hitCount() < 0 || s.missCount() < 0
                    || s.invalidCount() < 0 || s.unscorableCount() < 0
                    || s.hitCount() + s.missCount() + s.invalidCount() + s.unscorableCount() != s.totalEvents()) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Events summary counts are inconsistent.");
            }
        }
    }

    private double sanitizeQualityFactor(double rawQuality, MotionEventsSummaryDto summary) {
        if (!Double.isFinite(rawQuality) || summary == null || summary.totalEvents() <= 0 || summary.avgQualityScore() <= 0.0) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, rawQuality));
    }

    private long computeBoundedElapsedMs(Instant startedAt, Instant now, long clientElapsedMs, int maxDurationSec) {
        long wallMs = startedAt != null ? Math.max(0L, Duration.between(startedAt, now).toMillis()) : clientElapsedMs;
        long hardCapMs = maxDurationSec * 1000L;
        return Math.max(0L, Math.min(clientElapsedMs, Math.min(wallMs + 2000L, hardCapMs)));
    }

    private double resolveAdvancedMultiplier(GameV7MissionTemplate template) {
        try {
            JsonNode node = objectMapper.readTree(template.getRewardPolicyJson());
            Double configured = node.hasNonNull("advancedMultiplier") ? node.get("advancedMultiplier").asDouble() : null;
            return flagsService.clampAdvancedMultiplier(configured);
        } catch (Exception e) {
            return flagsService.clampAdvancedMultiplier(null);
        }
    }

    private record RewardPolicyValues(int baseCoins, int baseExp) {}

    private RewardPolicyValues parseRewardPolicy(GameV7MissionTemplate template) {
        try {
            JsonNode node = objectMapper.readTree(template.getRewardPolicyJson());
            int coins = node.hasNonNull("baseCoins") ? node.get("baseCoins").asInt() : flagsService.getDefaultBaseCoins();
            int exp = node.hasNonNull("baseExp") ? node.get("baseExp").asInt() : flagsService.getDefaultBaseExp();
            return new RewardPolicyValues(Math.max(0, coins), Math.max(0, exp));
        } catch (Exception e) {
            return new RewardPolicyValues(flagsService.getDefaultBaseCoins(), flagsService.getDefaultBaseExp());
        }
    }

    private JsonNode parseDifficultyProfile(GameV7MissionTemplate template, String difficulty) {
        try {
            JsonNode root = objectMapper.readTree(template.getDifficultyProfilesJson());
            if (difficulty != null && root.has(difficulty)) {
                return root.get(difficulty);
            }
            return root.path("EASY");
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private boolean supportsDifficulty(GameV7MissionTemplate template, String difficulty) {
        try {
            List<String> list = objectMapper.readValue(
                    template.getSupportedDifficultiesJson(), new TypeReference<List<String>>() {});
            return list.contains(difficulty);
        } catch (Exception e) {
            return true;
        }
    }

    private Map<String, Double> parseStatWeights(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Double>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<Integer> parseIntList(String json) {
        try {
            return new ArrayList<>(objectMapper.readValue(json, new TypeReference<List<Integer>>() {}));
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private int difficultyRank(String diff) {
        return switch (diff) {
            case "MEDIUM" -> 2;
            case "HARD" -> 3;
            default -> 1;
        };
    }

    private FinishMissionAttemptResponse buildReplayResponse(
            UUID tenantId,
            UUID studentId,
            GameMissionAttempt attempt,
            GameMissionAssignment assignment,
            GameV7DailySlot slot
    ) {
        String businessKey = "MISSION:" + assignment.getId() + ":" + slot.getSlotId() + ":" + attempt.getEntitlementIndex();
        GameV7RewardClaim claim = rewardClaimRepository
                .findByTenantIdAndStudentIdAndClaimKey(tenantId, studentId, businessKey)
                .orElse(null);

        GetCharacterStatsAndFormResponse statsAndForm =
                statFormService.getCharacterStatsAndForm(tenantId, studentId);

        int coins = claim != null ? claim.getCoinsAmount() : 0;
        int exp = claim != null ? claim.getExpAmount() : 0;
        UUID claimId = claim != null ? claim.getId() : attempt.getRewardClaimId();

        MissionResultDto resultDto = new MissionResultDto(
                attempt.getId(),
                true,
                attempt.getValidCount(),
                attempt.getMissCount(),
                attempt.getMaxCombo(),
                attempt.getQualityFactor() != null ? attempt.getQualityFactor() : 0.0,
                attempt.getVerificationReason() != null ? attempt.getVerificationReason() : "TARGET_MET",
                claimId,
                new RewardBreakdownDto(coins, exp, Map.of(), 0.0),
                List.of(),
                null
        );

        return new FinishMissionAttemptResponse(
                toAttemptDto(attempt),
                resultDto,
                buildPracticeQuota(assignment, slot),
                statsAndForm.stats(),
                statsAndForm.activeForm()
        );
    }

    private PracticeQuotaDto buildPracticeQuota(GameMissionAssignment assignment, GameV7DailySlot slot) {
        List<GameV7MissionEntitlement> ents = entitlementRepository
                .findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(assignment.getId(), slot.getSlotId());
        int maxRewarded = "STD_PHYSICAL".equals(slot.getSlotType()) ? 5 : 1;
        int consumed = (int) ents.stream().filter(e -> "CONSUMED".equals(e.getStatus())).count();
        int freeRem = (int) ents.stream()
                .filter(e -> "FREE".equals(e.getSource()) && ("AVAILABLE".equals(e.getStatus()) || "RESERVED".equals(e.getStatus())))
                .count();
        int unlockRem = (int) ents.stream()
                .filter(e -> "QUIZ".equals(e.getSource()) && ("LOCKED".equals(e.getStatus()) || "AVAILABLE".equals(e.getStatus()) || "RESERVED".equals(e.getStatus())))
                .count();
        Integer nextUnlockIdx = ents.stream()
                .filter(e -> "QUIZ".equals(e.getSource()) && "LOCKED".equals(e.getStatus()))
                .map(GameV7MissionEntitlement::getEntitlementIndex)
                .findFirst()
                .orElse(null);

        int durationCap = flagsService.getDailyDurationCapSec();
        int durationUsed = assignment.getDailyDurationUsedSec();
        boolean exhausted = (freeRem == 0 && unlockRem == 0) || durationUsed >= durationCap;

        String bDate = assignment.getBusinessDate() != null
                ? assignment.getBusinessDate().toString()
                : assignment.getLocalDate().toString();

        return new PracticeQuotaDto(
                bDate,
                slot.getSlotId(),
                maxRewarded,
                consumed,
                freeRem,
                unlockRem,
                nextUnlockIdx,
                durationUsed,
                durationCap,
                exhausted
        );
    }

    private MissionAttemptDto toAttemptDto(GameMissionAttempt a) {
        int ttl = 90;
        if (a.getLeaseExpiresAt() != null) {
            ttl = (int) Math.max(0, Duration.between(Instant.now(), a.getLeaseExpiresAt()).getSeconds());
        }
        return new MissionAttemptDto(
                a.getId(),
                a.getAssignmentId(),
                a.getSlotId(),
                a.getEntitlementIndex() != null ? a.getEntitlementIndex() : 0,
                a.getTemplateId(),
                a.getTemplateVersion() != null ? a.getTemplateVersion() : 1,
                a.getDifficulty(),
                a.getChallengeMode(),
                a.getMotionId(),
                a.getAlgorithmVersion(),
                a.getStatus(),
                new AttemptLeaseDto(a.getLeaseToken(), a.getDeviceId(), ttl, a.getLeaseExpiresAt(), a.getRevision()),
                a.getStartedAt(),
                a.getSubmittedAt(),
                a.getAccountedElapsedMs(),
                a.getRetryCount()
        );
    }

    private Map<String, Integer> toIntStatDeltas(Map<String, Double> deltas) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (deltas != null) {
            deltas.forEach((k, v) -> out.put(k, (int) Math.round(v != null ? v : 0.0)));
        }
        return out;
    }
}
