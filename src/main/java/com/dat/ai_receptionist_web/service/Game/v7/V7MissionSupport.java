package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

@Component
@RequiredArgsConstructor
public class V7MissionSupport {
    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final String V7_DAILY_MISSION_GROUP = "V7_DAILY";
    public static final int DEFAULT_LEASE_TTL_SECONDS = 90;

    private final ObjectMapper objectMapper;
    private final GameMissionAssignmentRepository assignmentRepo;
    private final GameMissionAttemptRepository attemptRepo;
    private final GameV7DailySlotRepository slotRepo;
    private final GameV7MissionEntitlementRepository entitlementRepo;
    private final GameV7MissionTemplateRepository templateRepo;

    public int difficultyRank(String difficulty) {
        if (difficulty == null) return 0;
        return switch (difficulty.toUpperCase(Locale.ROOT)) {
            case "EASY" -> 1;
            case "MEDIUM" -> 2;
            case "HARD" -> 3;
            default -> 0;
        };
    }

    public String clampDifficulty(String unlockedMax, List<String> supported) {
        int maxRank = difficultyRank(unlockedMax);
        String best = "EASY";
        int bestRank = 0;
        for (String diff : supported) {
            int rank = difficultyRank(diff);
            if (rank > 0 && rank <= maxRank && rank > bestRank) {
                best = diff;
                bestRank = rank;
            }
        }
        return best;
    }

    public List<String> readStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public List<Integer> readIntList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public JsonNode readJsonNode(String json) {
        if (json == null || json.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    public int resolveMaxDurationSec(UUID tenantId, String templateId, int templateVersion, String difficulty) {
        List<GameV7MissionTemplate> candidates = templateRepo.findByTemplateIdAndVersionForTenant(
                tenantId, templateId, templateVersion);
        if (candidates.isEmpty()) return 30;
        JsonNode profiles = readJsonNode(candidates.get(0).getDifficultyProfilesJson());
        JsonNode diffNode = profiles.path(difficulty != null ? difficulty : "EASY");
        int maxDur = diffNode.path("maxDurationSec").asInt(30);
        return maxDur > 0 ? maxDur : 30;
    }

    public ChallengeConfigDto buildChallengeConfig(GameV7MissionTemplate template, String difficulty) {
        String effectiveDiff = difficulty != null ? difficulty : "EASY";
        JsonNode profiles = readJsonNode(template.getDifficultyProfilesJson());
        JsonNode diffNode = profiles.path(effectiveDiff);
        int targetCount = diffNode.path("targetCount").asInt(10);
        int maxDurationSec = diffNode.path("maxDurationSec").asInt(25);
        Integer cueWindowMs = diffNode.hasNonNull("cueWindowMs") ? diffNode.get("cueWindowMs").asInt() : null;
        Double targetZone = diffNode.hasNonNull("targetZone") ? diffNode.get("targetZone").asDouble() : null;

        String mode = template.getChallengeMode() != null ? template.getChallengeMode() : "REP";
        String motionId = template.getMotionId() != null ? template.getMotionId() : "HIGH_KNEE_RUN";
        String sidePolicy = switch (mode) {
            case "RANDOM_REFLEX" -> "RANDOM_CUE";
            default -> ("HIGH_KNEE_RUN".equals(motionId) || "HIGH_KNEE_RAISE".equals(motionId))
                    ? "ALTERNATING" : "ANY";
        };
        Integer missLimit = "SURVIVAL".equals(mode) ? 3 : null;
        Integer comboTarget = "COMBO".equals(mode) ? targetCount : null;
        String algorithmVersion = "HIGH_LEG_SWING".equals(motionId) ? "5.0.2" : "5.0.1";

        return new ChallengeConfigDto(
                mode,
                motionId,
                targetCount,
                maxDurationSec,
                cueWindowMs,
                null,
                null,
                missLimit,
                comboTarget,
                targetZone,
                sidePolicy,
                algorithmVersion
        );
    }

    public void sweepExpiredAttempts(UUID tenantId, UUID studentId, Instant now) {
        List<GameMissionAttempt> active = attemptRepo.findByTenantIdAndStudentIdAndStatusIn(
                tenantId, studentId, List.of("CREATED", "ACTIVE"));
        for (GameMissionAttempt attempt : active) {
            if (attempt.getLeaseExpiresAt() != null && now.isAfter(attempt.getLeaseExpiresAt())) {
                expireAttemptInternal(attempt, null, now);
            }
        }
    }

    public boolean expireAttemptInternal(GameMissionAttempt attempt, Long clientElapsedMs, Instant now) {
        if ("EXPIRED".equals(attempt.getStatus())) {
            return false;
        }
        int maxDurationSec = resolveMaxDurationSec(
                attempt.getTenantId(),
                attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty()
        );
        long wallElapsedMs = Math.max(0L, Duration.between(attempt.getStartedAt(), now).toMillis());
        long capMs = maxDurationSec * 1000L;
        long candidate = clientElapsedMs != null
                ? Math.min(Math.max(0L, clientElapsedMs), wallElapsedMs)
                : Math.min(DEFAULT_LEASE_TTL_SECONDS * 1000L, wallElapsedMs);
        long newAccountedMs = Math.max(attempt.getAccountedElapsedMs(), Math.min(candidate, capMs));
        long deltaMs = Math.max(0L, newAccountedMs - attempt.getAccountedElapsedMs());

        attempt.setStatus("EXPIRED");
        attempt.setOutcome("EXPIRED");
        attempt.setFinishedAt(now);
        attempt.setAccountedElapsedMs(newAccountedMs);
        attempt.setRevision(attempt.getRevision() + 1);
        attemptRepo.save(attempt);

        boolean released = releaseReservedEntitlement(attempt, now);
        accountDurationDelta(attempt.getAssignmentId(), deltaMs);
        return released;
    }

    public boolean releaseReservedEntitlement(GameMissionAttempt attempt, Instant now) {
        if (attempt.getSlotId() == null || attempt.getEntitlementIndex() == null) {
            return false;
        }
        boolean released = false;
        Optional<GameV7MissionEntitlement> entOpt = entitlementRepo.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                attempt.getAssignmentId(), attempt.getSlotId(), attempt.getEntitlementIndex());
        if (entOpt.isPresent()) {
            GameV7MissionEntitlement ent = entOpt.get();
            if ("RESERVED".equals(ent.getStatus()) && attempt.getId().equals(ent.getReservedAttemptId())) {
                ent.setStatus("AVAILABLE");
                ent.setReservedAttemptId(null);
                ent.setUpdatedAt(now);
                entitlementRepo.save(ent);
                released = true;
            }
        }
        slotRepo.findByDailyAssignmentIdAndSlotId(attempt.getAssignmentId(), attempt.getSlotId())
                .ifPresent(slot -> {
                    if ("ATTEMPTING".equals(slot.getState())) {
                        slot.setState(slot.getFirstCompletedAt() != null ? "REWARDED" : "READY");
                        slot.setUpdatedAt(now);
                        slotRepo.save(slot);
                    }
                });
        return released;
    }

    public void accountDurationDelta(UUID assignmentId, long deltaMs) {
        if (deltaMs <= 0) return;
        assignmentRepo.findById(assignmentId).ifPresent(assignment -> {
            int addSec = (int) Math.max(1L, Math.round(deltaMs / 1000.0));
            assignment.setDailyDurationUsedSec(assignment.getDailyDurationUsedSec() + addSec);
            assignmentRepo.save(assignment);
        });
    }

    public long computeCappedElapsedMs(GameMissionAttempt attempt, long clientElapsedMs, int maxDurationSec, Instant now) {
        long wallElapsedMs = Math.max(0L, Duration.between(attempt.getStartedAt(), now).toMillis());
        long capMs = maxDurationSec * 1000L;
        long bounded = Math.min(Math.max(0L, clientElapsedMs), Math.min(wallElapsedMs, capMs));
        return Math.max(attempt.getAccountedElapsedMs(), bounded);
    }

    public PracticeQuotaDto buildPracticeQuota(
            GameMissionAssignment assignment,
            GameV7DailySlot slot,
            List<GameV7MissionEntitlement> entitlements,
            int dailyDurationCapSec
    ) {
        String businessDate = (assignment.getBusinessDate() != null
                ? assignment.getBusinessDate() : assignment.getLocalDate()).toString();
        int maxRewarded = "STD_PHYSICAL".equals(slot.getSlotType()) ? 5 : 1;
        int completed = 0;
        int freeRemaining = 0;
        int unlockableRemaining = 0;
        boolean free012Consumed = true;
        boolean e3Locked = false;
        boolean e3Consumed = false;
        boolean e4Locked = false;

        for (GameV7MissionEntitlement e : entitlements) {
            String status = e.getStatus();
            if ("CONSUMED".equals(status)) {
                completed++;
            }
            if ("FREE".equals(e.getSource()) && ("AVAILABLE".equals(status) || "RESERVED".equals(status))) {
                freeRemaining++;
            }
            if ("QUIZ".equals(e.getSource()) && ("LOCKED".equals(status) || "AVAILABLE".equals(status) || "RESERVED".equals(status))) {
                unlockableRemaining++;
            }
            if (e.getEntitlementIndex() <= 2 && !"CONSUMED".equals(status)) {
                free012Consumed = false;
            }
            if (e.getEntitlementIndex() == 3) {
                e3Locked = "LOCKED".equals(status);
                e3Consumed = "CONSUMED".equals(status);
            }
            if (e.getEntitlementIndex() == 4) {
                e4Locked = "LOCKED".equals(status);
            }
        }

        Integer nextUnlockIdx = null;
        if ("STD_PHYSICAL".equals(slot.getSlotType())) {
            if (free012Consumed && e3Locked) {
                nextUnlockIdx = 3;
            } else if (e3Consumed && e4Locked) {
                nextUnlockIdx = 4;
            }
        }

        boolean exhausted = (freeRemaining == 0 && unlockableRemaining == 0)
                || assignment.getDailyDurationUsedSec() >= dailyDurationCapSec;

        return new PracticeQuotaDto(
                businessDate,
                slot.getSlotId(),
                maxRewarded,
                completed,
                freeRemaining,
                unlockableRemaining,
                nextUnlockIdx,
                assignment.getDailyDurationUsedSec(),
                dailyDurationCapSec,
                exhausted
        );
    }

    public RewardEntitlementDto toEntitlementDto(GameV7MissionEntitlement e) {
        return new RewardEntitlementDto(
                e.getId(),
                e.getDailyAssignmentId(),
                e.getSlotId(),
                e.getEntitlementIndex(),
                e.getSource(),
                e.getStatus(),
                e.getUnlockProofId(),
                e.getReservedAttemptId(),
                e.getConsumedAttemptId()
        );
    }

    public DailyMissionSlotDto toSlotDto(GameV7DailySlot slot, List<GameV7MissionEntitlement> entitlements) {
        return new DailyMissionSlotDto(
                slot.getDailyAssignmentId(),
                slot.getSlotId(),
                slot.getSlotType(),
                slot.getTemplateId(),
                slot.getTemplateVersion(),
                slot.getPlayableDifficulty(),
                slot.getUnlockedDifficultyMax(),
                slot.getState(),
                slot.getFirstCompletedAt(),
                entitlements.stream().map(this::toEntitlementDto).toList(),
                slot.isEligible(),
                slot.getIneligibleReason(),
                slot.getFallbackTemplateId()
        );
    }

    public MissionAttemptDto toAttemptDto(GameMissionAttempt attempt) {
        AttemptLeaseDto lease = new AttemptLeaseDto(
                attempt.getLeaseToken(),
                attempt.getDeviceId(),
                DEFAULT_LEASE_TTL_SECONDS,
                attempt.getLeaseExpiresAt(),
                attempt.getRevision()
        );
        return new MissionAttemptDto(
                attempt.getId(),
                attempt.getAssignmentId(),
                attempt.getSlotId(),
                attempt.getEntitlementIndex() != null ? attempt.getEntitlementIndex() : 0,
                attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty(),
                attempt.getChallengeMode(),
                attempt.getMotionId(),
                attempt.getAlgorithmVersion(),
                attempt.getStatus(),
                lease,
                attempt.getStartedAt(),
                attempt.getSubmittedAt(),
                attempt.getAccountedElapsedMs(),
                attempt.getRetryCount()
        );
    }
}
