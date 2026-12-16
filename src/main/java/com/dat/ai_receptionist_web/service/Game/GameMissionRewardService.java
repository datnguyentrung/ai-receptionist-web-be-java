package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import com.dat.ai_receptionist_web.domain.Game.GameRewardLedger;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.AttendanceFormOutcome;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.RewardClaimDto;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.StatFormUpdateResult;
import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.QuizRewardClaimDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import com.dat.ai_receptionist_web.repository.Game.GameRewardLedgerRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
public class GameMissionRewardService implements GameDailyQuizRewardDelegate, GameMissionRewardDelegate {

    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<Integer> DAILY_MILESTONES = List.of(2, 3, 5);

    private final GameActivityRecordRepository activityRepository;
    private final GameMissionDayRepository missionDayRepository;
    private final GameContentCatalogRepository catalogRepository;
    private final GameRewardLedgerRepository rewardLedgerRepository;
    private final GamePlayerRepository playerRepository;
    private final GameProfileEconomyService economyService;
    private final GameCharacterStatFormService statFormService;
    private final GameExperimentalFeatureFlagsService flagsService;
    private final GameMissionSupport support;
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

        GameActivityRecord attempt = activityRepository
                .findByIdAndTenantIdAndStudentIdAndActivityType(attemptId, tenantId, studentId, GameActivityRecord.TYPE_MISSION)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Mission attempt not found."));

        GameMissionDay day = missionDayRepository.findById(attempt.getMissionDayId())
                .filter(d -> d.getTenantId().equals(tenantId) && d.getStudentId().equals(studentId))
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily assignment not found."));

        List<EmbeddedSlot> slots = support.readSlots(day);
        EmbeddedSlot slot = support.findSlot(slots, attempt.getSlotId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily mission slot not found."));

        // Idempotent replay check
        if ("VERIFIED".equals(attempt.getStatus()) && req.idempotencyKey().equals(attempt.getIdempotencyKey())) {
            return buildReplayResponse(tenantId, studentId, attempt, day, slot);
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

        EmbeddedEntitlement entitlement = support.findEntitlement(slot, attempt.getEntitlementIndex())
                .orElseThrow(() -> new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Entitlement not found."));

        if (!"RESERVED".equals(entitlement.getStatus()) || !attempt.getId().equals(entitlement.getReservedAttemptId())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Entitlement is not reserved for this attempt.");
        }

        ObjectNode payload = support.readPayload(attempt);

        if (attempt.getLeaseExpiresAt() != null && attempt.getLeaseExpiresAt().isBefore(now)) {
            releaseEntitlement(day, slots, entitlement);
            attempt.setStatus("EXPIRED");
            attempt.setOutcome("EXPIRED");
            payload.put("verificationReason", "LEASE_EXPIRED");
            support.writePayload(attempt, payload);
            activityRepository.save(attempt);
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Attempt lease expired.");
        }

        if (!todayVn.equals(day.getBusinessDate())) {
            releaseEntitlement(day, slots, entitlement);
            attempt.setStatus("EXPIRED");
            attempt.setOutcome("EXPIRED");
            payload.put("verificationReason", "BUSINESS_DATE_ROLLOVER");
            support.writePayload(attempt, payload);
            activityRepository.save(attempt);
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Assignment businessDate is no longer active.");
        }

        // Template & version verification
        GameContentCatalog template = catalogRepository
                .findMissionTemplateByCodeAndVersionForTenant(tenantId, attempt.getTemplateId(), attempt.getTemplateVersion())
                .stream()
                .findFirst()
                .orElseThrow(() -> new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Mission template not found."));

        JsonNode spec = support.readSpec(template);
        if (!flagsService.allowsTemplate(template)
                || !"AI_CAMERA".equals(spec.path("verificationKind").asText(""))
                || !slot.isEligible()
                || slot.getTemplateVersion() != attempt.getTemplateVersion()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Template or slot is not eligible.");
        }

        String attemptAlgo = payload.path("algorithmVersion").asText(null);
        if (!flagsService.isAllowedAlgorithmVersion(req.algorithmVersion())
                || (attemptAlgo != null && !attemptAlgo.equals(req.algorithmVersion()))) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Unsupported or mismatched algorithmVersion.");
        }

        // Parse difficulty profile & bounds
        JsonNode diffProfile = parseDifficultyProfile(spec, attempt.getDifficulty());
        int targetCount = Math.max(1, diffProfile.path("targetCount").asInt(10));
        int maxDurationSec = Math.max(10, diffProfile.path("maxDurationSec").asInt(30));
        String challengeMode = payload.path("challengeMode").asText("REP");
        Integer missLimit = diffProfile.hasNonNull("missLimit")
                ? Integer.valueOf(diffProfile.get("missLimit").asInt())
                : ("SURVIVAL".equals(challengeMode) ? Integer.valueOf(3) : null);

        validatePayloadBounds(req, targetCount, maxDurationSec);

        double sanitizedQuality = sanitizeQualityFactor(req.qualityFactor(), req.eventsSummary());
        long accountedDeltaMs = computeBoundedElapsedMs(attempt.getStartedAt(), now, req.clientElapsedMs(), maxDurationSec);
        long prevAccounted = payload.path("accountedElapsedMs").asLong(0L);
        payload.put("accountedElapsedMs", Math.max(prevAccounted, accountedDeltaMs));
        payload.put("validCount", req.validCount());
        payload.put("validReps", req.validCount());
        payload.put("missCount", req.missCount());
        payload.put("maxCombo", req.maxCombo());
        payload.put("qualityFactor", sanitizedQuality);
        payload.set("eventsSummary", objectMapper.valueToTree(req.eventsSummary()));

        attempt.setScore(req.validCount());
        attempt.setSubmittedAt(now);
        attempt.setFinishedAt(now);
        attempt.setIdempotencyKey(req.idempotencyKey());

        int addedSec = (int) Math.ceil(accountedDeltaMs / 1000.0);
        day.setDailyDurationUsedSec(day.getDailyDurationUsedSec() + Math.max(0, addedSec));

        // Check unscorable / failed outcomes (release entitlement, do NOT grant rewards)
        boolean unscorable = req.eventsSummary() != null
                && req.eventsSummary().unscorableCount() > 0
                && req.validCount() == 0
                && req.eventsSummary().hitCount() == 0;

        if (unscorable) {
            return settleNonPassing(tenantId, studentId, attempt, payload, day, slots, slot, entitlement,
                    "UNSCORABLE", "TRACKING_LOST", sanitizedQuality);
        }
        if (req.validCount() < targetCount) {
            return settleNonPassing(tenantId, studentId, attempt, payload, day, slots, slot, entitlement,
                    "REJECTED", "INSUFFICIENT_REPS", sanitizedQuality);
        }
        if (missLimit != null && req.missCount() > missLimit) {
            return settleNonPassing(tenantId, studentId, attempt, payload, day, slots, slot, entitlement,
                    "REJECTED", "MISS_LIMIT_EXCEEDED", sanitizedQuality);
        }

        // === PASSING ATTEMPT: Atomic Single DB Transaction ===
        attempt.setStatus("VERIFIED");
        attempt.setOutcome("PASSED");
        attempt.setPassed(true);
        attempt.setVersion(attempt.getVersion() + 1);
        payload.put("verificationReason", "TARGET_MET");

        entitlement.setStatus("CONSUMED");
        entitlement.setConsumedAttemptId(attempt.getId());
        entitlement.setReservedAttemptId(null);

        // Compute authoritative rewards (exceeding targetCount gives 0 extra reward)
        boolean isAdvancedPhysical = "ADV_PHYSICAL".equals(slot.getSlotType()) || "ADVANCED".equals(template.getTier());
        double advMult = isAdvancedPhysical ? resolveAdvancedMultiplier(spec) : 1.0;

        RewardPolicyValues policy = parseRewardPolicy(spec);
        int coins = (int) Math.round(policy.baseCoins() * advMult);
        int exp = (int) Math.round(policy.baseExp() * advMult);

        // Insert reward claim via PostgreSQL INSERT ... ON CONFLICT DO NOTHING
        String businessKey = "MISSION:" + day.getId() + ":" + slot.getSlotId() + ":" + attempt.getEntitlementIndex();
        UUID claimId = UUID.randomUUID();
        int claimInserted = rewardLedgerRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                GameRewardLedger.ENTRY_REWARD_CLAIM,
                businessKey,
                "G",
                coins,
                null,
                exp,
                "MISSION_PHYSICAL",
                businessKey,
                null,
                "{}",
                now
        );

        if (claimInserted == 0) {
            support.writePayload(attempt, payload);
            activityRepository.save(attempt);
            support.writeSlots(day, slots);
            missionDayRepository.save(day);
            return buildReplayResponse(tenantId, studentId, attempt, day, slot);
        }

        payload.put("rewardClaimId", claimId.toString());
        support.writePayload(attempt, payload);
        activityRepository.save(attempt);

        if (coins > 0) {
            economyService.applyLedgerMutation(studentId, "G", coins, "MISSION_PHYSICAL", businessKey);
        }
        if (exp > 0) {
            economyService.grantAccountXp(studentId, exp);
        }

        // Update 6 character stats & Active Form
        Map<String, Double> statWeights = parseStatWeights(spec.path("statWeights"));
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

        // Update daily milestones (2/5, 3/5, 5/5) for first completion of STD_* slots only
        List<Integer> milestonesTriggered = applyFirstCompletionAndMilestones(
                tenantId, studentId, day, slot, todayVn, now);

        // Unlock next difficulty tier (EASY -> MEDIUM -> HARD) on verified completion
        String nextUnlocked = unlockNextDifficultyTier(tenantId, studentId, template, spec, slot, attempt.getDifficulty(), now);

        slot.setState("REWARDED");
        support.writeSlots(day, slots);
        missionDayRepository.save(day);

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
                support.toAttemptDto(attempt),
                resultDto,
                support.buildPracticeQuota(day, slot, flagsService.getDailyDurationCapSec()),
                statResult.stats(),
                statResult.activeForm()
        );
    }

    /**
     * Called by Quiz Engine inside the same DB transaction when a DAILY knowledge quiz passes.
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
        GameMissionDay day = missionDayRepository.findById(dailyAssignmentId)
                .filter(d -> d.getTenantId().equals(tenantId) && d.getStudentId().equals(studentId))
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily assignment not found."));

        List<EmbeddedSlot> slots = support.readSlots(day);
        EmbeddedSlot slot = support.findSlot(slots, slotId)
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND, "Daily slot not found."));

        GameContentCatalog template = catalogRepository
                .findMissionTemplateByCodeAndVersionForTenant(tenantId, slot.getTemplateId(), slot.getTemplateVersion())
                .stream()
                .findFirst()
                .orElse(null);

        JsonNode spec = template != null ? support.readSpec(template) : objectMapper.createObjectNode();
        int coins = template != null ? parseRewardPolicy(spec).baseCoins() : flagsService.getDailyQuizCoins();
        int exp = template != null ? parseRewardPolicy(spec).baseExp() : flagsService.getDailyQuizExp();

        String businessKey = "MISSION:" + dailyAssignmentId + ":" + slotId + ":0";
        UUID claimId = UUID.randomUUID();
        Instant now = Instant.now();

        int inserted = rewardLedgerRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                GameRewardLedger.ENTRY_REWARD_CLAIM,
                businessKey,
                "G",
                coins,
                null,
                exp,
                "MISSION_QUIZ",
                businessKey,
                null,
                "{}",
                now
        );

        if (inserted == 0) {
            GameRewardLedger existing = rewardLedgerRepository
                    .findByTenantIdAndStudentIdAndOperationKey(tenantId, studentId, businessKey)
                    .orElseThrow();
            return new QuizRewardClaimDto(
                    existing.getId(),
                    existing.getOperationKey(),
                    existing.getReason(),
                    existing.getDeltaAmount(),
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
        support.findEntitlement(slot, 0).ifPresent(ent -> ent.setStatus("CONSUMED"));

        // Knowledge missions: isPhysical=false (never auto-restores physical form)
        Map<String, Double> weights = template != null
                ? parseStatWeights(spec.path("statWeights"))
                : Map.of("INT", 1.0);
        StatFormUpdateResult statResult = statFormService.applyMissionStatAndFormGrowth(
                tenantId, studentId, weights, slot.getPlayableDifficulty(), 1.0, false, 1.0, effectiveDate);

        applyFirstCompletionAndMilestones(tenantId, studentId, day, slot, effectiveDate, now);
        slot.setState("REWARDED");
        support.writeSlots(day, slots);
        missionDayRepository.save(day);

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
     * Called on coach-confirmed attendance (/api/v1/game/missions/attendance/confirm).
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

        int inserted = rewardLedgerRepository.insertIgnore(
                claimId,
                tenantId,
                studentId,
                GameRewardLedger.ENTRY_REWARD_CLAIM,
                businessKey,
                "G",
                coins,
                null,
                exp,
                "ATTENDANCE",
                businessKey,
                null,
                "{}",
                now
        );

        if (inserted == 0) {
            GameRewardLedger existing = rewardLedgerRepository
                    .findByTenantIdAndStudentIdAndOperationKey(tenantId, studentId, businessKey)
                    .orElseThrow();
            ActiveFormDto currentForm = statFormService.getActiveForm(tenantId, studentId, effectiveDate);
            return new ConfirmAttendanceResponse(
                    true,
                    new RewardClaimDto(
                            existing.getId(),
                            existing.getOperationKey(),
                            existing.getReason(),
                            existing.getDeltaAmount(),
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
            GameActivityRecord attempt,
            ObjectNode payload,
            GameMissionDay day,
            List<EmbeddedSlot> slots,
            EmbeddedSlot slot,
            EmbeddedEntitlement entitlement,
            String status,
            String reason,
            double qualityFactor
    ) {
        attempt.setStatus(status);
        attempt.setOutcome(status);
        attempt.setPassed(false);
        attempt.setVersion(attempt.getVersion() + 1);
        payload.put("verificationReason", reason);
        support.writePayload(attempt, payload);
        activityRepository.save(attempt);

        releaseEntitlement(day, slots, entitlement);

        GetCharacterStatsAndFormResponse statsAndForm =
                statFormService.getCharacterStatsAndForm(tenantId, studentId);

        MissionResultDto resultDto = new MissionResultDto(
                attempt.getId(),
                false,
                payload.path("validCount").asInt(0),
                payload.path("missCount").asInt(0),
                payload.path("maxCombo").asInt(0),
                qualityFactor,
                reason,
                null,
                new RewardBreakdownDto(0, 0, Map.of(), 0.0),
                List.of(),
                null
        );

        return new FinishMissionAttemptResponse(
                support.toAttemptDto(attempt),
                resultDto,
                support.buildPracticeQuota(day, slot, flagsService.getDailyDurationCapSec()),
                statsAndForm.stats(),
                statsAndForm.activeForm()
        );
    }

    private void releaseEntitlement(GameMissionDay day, List<EmbeddedSlot> slots, EmbeddedEntitlement entitlement) {
        entitlement.setStatus("AVAILABLE");
        entitlement.setReservedAttemptId(null);
        support.writeSlots(day, slots);
        missionDayRepository.save(day);
    }

    private List<Integer> applyFirstCompletionAndMilestones(
            UUID tenantId,
            UUID studentId,
            GameMissionDay day,
            EmbeddedSlot slot,
            LocalDate businessDate,
            Instant now
    ) {
        if (slot.getSlotType() == null || !slot.getSlotType().startsWith("STD_")) {
            return List.of();
        }
        if (slot.getFirstCompletedAt() == null) {
            slot.setFirstCompletedAt(now);
            day.setStandardCompletedCount(day.getStandardCompletedCount() + 1);
        }

        List<Integer> claimed = new ArrayList<>(support.readIntList(day.getMilestonesClaimedJson()));
        List<Integer> triggered = new ArrayList<>();

        for (int milestone : DAILY_MILESTONES) {
            if (day.getStandardCompletedCount() >= milestone && !claimed.contains(milestone)) {
                String milestoneKey = "MILESTONE:" + tenantId + ":" + studentId + ":" + businessDate + ":" + milestone;
                int mCoins = flagsService.getMilestoneCoins(milestone);
                int mExp = flagsService.getMilestoneExp(milestone);
                int inserted = rewardLedgerRepository.insertIgnore(
                        UUID.randomUUID(),
                        tenantId,
                        studentId,
                        GameRewardLedger.ENTRY_REWARD_CLAIM,
                        milestoneKey,
                        "G",
                        mCoins,
                        null,
                        mExp,
                        "DAILY_MILESTONE",
                        milestoneKey,
                        null,
                        "{}",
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

        day.setMilestonesClaimedJson(toJson(claimed));
        return triggered;
    }

    private String unlockNextDifficultyTier(
            UUID tenantId,
            UUID studentId,
            GameContentCatalog template,
            JsonNode spec,
            EmbeddedSlot slot,
            String completedDifficulty,
            Instant now
    ) {
        String candidateNext = switch (completedDifficulty) {
            case "EASY" -> "MEDIUM";
            case "MEDIUM" -> "HARD";
            default -> null;
        };
        if (candidateNext == null || !supportsDifficulty(spec, candidateNext)) {
            return null;
        }

        GamePlayer player = playerRepository.findByTenantIdAndStudentId(tenantId, studentId).orElse(null);
        if (player == null) {
            player = economyService.getOrCreatePlayer(tenantId, studentId, null);
        }

        JsonNode rootNode = support.readJsonNode(player.getDifficultyUnlocks());
        ObjectNode unlocksObj = rootNode instanceof ObjectNode obj ? obj : objectMapper.createObjectNode();

        String currentMax = "EASY";
        JsonNode existing = unlocksObj.get(template.getCode());
        if (existing != null) {
            if (existing.isTextual()) {
                currentMax = existing.asText("EASY");
            } else if (existing.isObject() && existing.hasNonNull("unlockedDifficultyMax")) {
                currentMax = existing.get("unlockedDifficultyMax").asText("EASY");
            }
        }

        if (difficultyRank(candidateNext) > difficultyRank(currentMax)) {
            ObjectNode entry = objectMapper.createObjectNode();
            entry.put("unlockedDifficultyMax", candidateNext);
            entry.put("updatedAt", now.toString());
            unlocksObj.set(template.getCode(), entry);
            player.setDifficultyUnlocks(toJson(unlocksObj));
            player.setUpdatedAt(now);
            playerRepository.save(player);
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

    private double resolveAdvancedMultiplier(JsonNode spec) {
        JsonNode node = spec.path("rewardPolicy");
        Double configured = node.hasNonNull("advancedMultiplier") ? node.get("advancedMultiplier").asDouble() : null;
        return flagsService.clampAdvancedMultiplier(configured);
    }

    private record RewardPolicyValues(int baseCoins, int baseExp) {}

    private RewardPolicyValues parseRewardPolicy(JsonNode spec) {
        JsonNode node = spec.path("rewardPolicy");
        int coins = node.hasNonNull("baseCoins") ? node.get("baseCoins").asInt() : flagsService.getDefaultBaseCoins();
        int exp = node.hasNonNull("baseExp") ? node.get("baseExp").asInt() : flagsService.getDefaultBaseExp();
        return new RewardPolicyValues(Math.max(0, coins), Math.max(0, exp));
    }

    private JsonNode parseDifficultyProfile(JsonNode spec, String difficulty) {
        JsonNode root = spec.path("difficultyProfiles");
        if (difficulty != null && root.has(difficulty)) {
            return root.get(difficulty);
        }
        return root.path("EASY");
    }

    private boolean supportsDifficulty(JsonNode spec, String difficulty) {
        List<String> list = support.readStringList(spec.path("supportedDifficulties"));
        return list.isEmpty() || list.contains(difficulty);
    }

    private Map<String, Double> parseStatWeights(JsonNode node) {
        if (node == null || !node.isObject()) return Map.of();
        try {
            return objectMapper.convertValue(node, new TypeReference<Map<String, Double>>() {});
        } catch (Exception e) {
            return Map.of();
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
            GameActivityRecord attempt,
            GameMissionDay day,
            EmbeddedSlot slot
    ) {
        String businessKey = "MISSION:" + day.getId() + ":" + slot.getSlotId() + ":" + attempt.getEntitlementIndex();
        GameRewardLedger claim = rewardLedgerRepository
                .findByTenantIdAndStudentIdAndOperationKey(tenantId, studentId, businessKey)
                .orElse(null);

        GetCharacterStatsAndFormResponse statsAndForm =
                statFormService.getCharacterStatsAndForm(tenantId, studentId);

        ObjectNode payload = support.readPayload(attempt);
        int coins = claim != null ? claim.getDeltaAmount() : 0;
        int exp = claim != null ? claim.getExpAmount() : 0;
        UUID claimId = claim != null ? claim.getId()
                : (payload.hasNonNull("rewardClaimId") ? UUID.fromString(payload.get("rewardClaimId").asText()) : null);

        MissionResultDto resultDto = new MissionResultDto(
                attempt.getId(),
                true,
                payload.path("validCount").asInt(attempt.getScore()),
                payload.path("missCount").asInt(0),
                payload.path("maxCombo").asInt(0),
                payload.path("qualityFactor").asDouble(0.0),
                payload.path("verificationReason").asText("TARGET_MET"),
                claimId,
                new RewardBreakdownDto(coins, exp, Map.of(), 0.0),
                List.of(),
                null
        );

        return new FinishMissionAttemptResponse(
                support.toAttemptDto(attempt),
                resultDto,
                support.buildPracticeQuota(day, slot, flagsService.getDailyDurationCapSec()),
                statsAndForm.stats(),
                statsAndForm.activeForm()
        );
    }

    private Map<String, Integer> toIntStatDeltas(Map<String, Double> deltas) {
        if (deltas == null || deltas.isEmpty()) return Map.of();
        Map<String, Integer> out = new LinkedHashMap<>();
        deltas.forEach((k, v) -> out.put(k, (int) Math.round(v != null ? v : 0.0)));
        return out;
    }
}
