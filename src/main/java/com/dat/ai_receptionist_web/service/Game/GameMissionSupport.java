package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

@Component
@RequiredArgsConstructor
public class GameMissionSupport {
    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final String DAILY_MISSION_GROUP = GameMissionDay.GROUP_DAILY;
    public static final int DEFAULT_LEASE_TTL_SECONDS = 90;

    private final ObjectMapper objectMapper;
    private final GameMissionDayRepository missionDayRepo;
    private final GameActivityRecordRepository activityRepo;
    private final GameContentCatalogRepository catalogRepo;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EmbeddedSlot {
        private UUID dailySlotId;
        private String slotId;
        private String slotType;
        private String templateId;
        private int templateVersion = 1;
        private String missionGroup;
        private String playableDifficulty = "EASY";
        private String unlockedDifficultyMax = "EASY";
        private String state = "ASSIGNED";
        private Instant firstCompletedAt;
        private boolean eligible = true;
        private String ineligibleReason;
        private String fallbackTemplateId;
        private List<EmbeddedEntitlement> entitlements = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EmbeddedEntitlement {
        private UUID entitlementId;
        private int entitlementIndex;
        private String source;
        private String status;
        private UUID reservedAttemptId;
        private UUID consumedAttemptId;
        private UUID unlockProofId;
    }

    public List<EmbeddedSlot> readSlots(GameMissionDay day) {
        if (day == null || day.getSlotsJson() == null || day.getSlotsJson().isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<EmbeddedSlot> list = objectMapper.readValue(day.getSlotsJson(), new TypeReference<>() {});
            for (EmbeddedSlot s : list) {
                if (s.getEntitlements() == null) {
                    s.setEntitlements(new ArrayList<>());
                }
            }
            return list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public void writeSlots(GameMissionDay day, List<EmbeddedSlot> slots) {
        try {
            day.setSlotsJson(objectMapper.writeValueAsString(slots != null ? slots : List.of()));
            day.setUpdatedAt(Instant.now());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize mission day slots", e);
        }
    }

    public Optional<EmbeddedSlot> findSlot(List<EmbeddedSlot> slots, String slotId) {
        if (slotId == null) return Optional.empty();
        return slots.stream().filter(s -> slotId.equals(s.getSlotId())).findFirst();
    }

    public Optional<EmbeddedEntitlement> findEntitlement(EmbeddedSlot slot, int index) {
        if (slot == null || slot.getEntitlements() == null) return Optional.empty();
        return slot.getEntitlements().stream()
                .filter(e -> e.getEntitlementIndex() == index)
                .findFirst();
    }

    public ObjectNode readPayload(GameActivityRecord record) {
        if (record == null || record.getPayloadJson() == null || record.getPayloadJson().isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(record.getPayloadJson());
            return node instanceof ObjectNode obj ? obj : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    public void writePayload(GameActivityRecord record, ObjectNode payload) {
        try {
            record.setPayloadJson(objectMapper.writeValueAsString(payload != null ? payload : objectMapper.createObjectNode()));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize activity payload", e);
        }
    }

    public JsonNode readSpec(GameContentCatalog item) {
        if (item == null || item.getSpecJson() == null || item.getSpecJson().isBlank()) {
            return objectMapper.createObjectNode();
        }
        return readJsonNode(item.getSpecJson());
    }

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

    public List<String> readStringList(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonNode n : arrayNode) {
            if (n.isTextual()) out.add(n.asText());
        }
        return out;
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

    public int resolveMaxDurationSec(String templateId, int templateVersion, String difficulty) {
        List<GameContentCatalog> candidates = catalogRepo.findMissionTemplateByCodeAndVersion(
                templateId, templateVersion);
        if (candidates.isEmpty()) return 30;
        JsonNode profiles = readSpec(candidates.get(0)).path("difficultyProfiles");
        JsonNode diffNode = profiles.path(difficulty != null ? difficulty : "EASY");
        int maxDur = diffNode.path("maxDurationSec").asInt(30);
        return maxDur > 0 ? maxDur : 30;
    }

    public ChallengeConfigDto buildChallengeConfig(GameContentCatalog template, String difficulty) {
        String effectiveDiff = difficulty != null ? difficulty : "EASY";
        JsonNode spec = readSpec(template);
        JsonNode diffNode = spec.path("difficultyProfiles").path(effectiveDiff);
        int targetCount = diffNode.path("targetCount").asInt(10);
        int maxDurationSec = diffNode.path("maxDurationSec").asInt(25);
        Integer cueWindowMs = diffNode.hasNonNull("cueWindowMs") ? diffNode.get("cueWindowMs").asInt() : null;
        Double targetZone = diffNode.hasNonNull("targetZone") ? diffNode.get("targetZone").asDouble() : null;

        String mode = spec.path("challengeMode").asText("REP");
        if (mode.isBlank()) mode = "REP";
        String motionId = spec.path("motionId").asText("HIGH_KNEE_RUN");
        if (motionId.isBlank()) motionId = "HIGH_KNEE_RUN";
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

    public void sweepExpiredAttempts(UUID studentId, Instant now) {
        List<GameActivityRecord> active = activityRepo.findByStudentIdAndActivityTypeAndStatusIn(
                studentId, GameActivityRecord.TYPE_MISSION, List.of("CREATED", "ACTIVE"));
        for (GameActivityRecord attempt : active) {
            if (attempt.getLeaseExpiresAt() != null && now.isAfter(attempt.getLeaseExpiresAt())) {
                expireAttemptInternal(attempt, null, now);
            }
        }
    }

    public boolean expireAttemptInternal(GameActivityRecord attempt, Long clientElapsedMs, Instant now) {
        if ("EXPIRED".equals(attempt.getStatus())) {
            return false;
        }
        int maxDurationSec = resolveMaxDurationSec(
                attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty()
        );
        ObjectNode payload = readPayload(attempt);
        long prevAccounted = payload.path("accountedElapsedMs").asLong(0L);
        long wallElapsedMs = Math.max(0L, Duration.between(attempt.getStartedAt(), now).toMillis());
        long capMs = maxDurationSec * 1000L;
        long candidate = clientElapsedMs != null
                ? Math.min(Math.max(0L, clientElapsedMs), wallElapsedMs)
                : Math.min(DEFAULT_LEASE_TTL_SECONDS * 1000L, wallElapsedMs);
        long newAccountedMs = Math.max(prevAccounted, Math.min(candidate, capMs));
        long deltaMs = Math.max(0L, newAccountedMs - prevAccounted);

        attempt.setStatus("EXPIRED");
        attempt.setOutcome("EXPIRED");
        attempt.setFinishedAt(now);
        payload.put("accountedElapsedMs", newAccountedMs);
        writePayload(attempt, payload);
        attempt.setVersion(attempt.getVersion() + 1);
        activityRepo.save(attempt);

        boolean released = releaseReservedEntitlement(attempt, now);
        accountDurationDelta(attempt.getMissionDayId(), deltaMs);
        return released;
    }

    public boolean releaseReservedEntitlement(GameActivityRecord attempt, Instant now) {
        if (attempt.getMissionDayId() == null || attempt.getSlotId() == null || attempt.getEntitlementIndex() == null) {
            return false;
        }
        Optional<GameMissionDay> dayOpt = missionDayRepo.findById(attempt.getMissionDayId());
        if (dayOpt.isEmpty()) {
            return false;
        }
        GameMissionDay day = dayOpt.get();
        List<EmbeddedSlot> slots = readSlots(day);
        boolean released = false;
        boolean modified = false;

        Optional<EmbeddedSlot> slotOpt = findSlot(slots, attempt.getSlotId());
        if (slotOpt.isPresent()) {
            EmbeddedSlot slot = slotOpt.get();
            Optional<EmbeddedEntitlement> entOpt = findEntitlement(slot, attempt.getEntitlementIndex());
            if (entOpt.isPresent()) {
                EmbeddedEntitlement ent = entOpt.get();
                if ("RESERVED".equals(ent.getStatus()) && attempt.getId().equals(ent.getReservedAttemptId())) {
                    ent.setStatus("AVAILABLE");
                    ent.setReservedAttemptId(null);
                    released = true;
                    modified = true;
                }
            }
            if ("ATTEMPTING".equals(slot.getState())) {
                slot.setState(slot.getFirstCompletedAt() != null ? "REWARDED" : "READY");
                modified = true;
            }
        }
        if (modified) {
            writeSlots(day, slots);
            missionDayRepo.save(day);
        }
        return released;
    }

    public void accountDurationDelta(UUID missionDayId, long deltaMs) {
        if (missionDayId == null || deltaMs <= 0) return;
        missionDayRepo.findById(missionDayId).ifPresent(day -> {
            int addSec = (int) Math.max(1L, Math.round(deltaMs / 1000.0));
            day.setDailyDurationUsedSec(day.getDailyDurationUsedSec() + addSec);
            day.setUpdatedAt(Instant.now());
            missionDayRepo.save(day);
        });
    }

    public long computeCappedElapsedMs(GameActivityRecord attempt, long clientElapsedMs, int maxDurationSec, Instant now) {
        long prevAccounted = readPayload(attempt).path("accountedElapsedMs").asLong(0L);
        long wallElapsedMs = Math.max(0L, Duration.between(attempt.getStartedAt(), now).toMillis());
        long capMs = maxDurationSec * 1000L;
        long bounded = Math.min(Math.max(0L, clientElapsedMs), Math.min(wallElapsedMs, capMs));
        return Math.max(prevAccounted, bounded);
    }

    public PracticeQuotaDto buildPracticeQuota(
            GameMissionDay day,
            EmbeddedSlot slot,
            int dailyDurationCapSec
    ) {
        String businessDate = day.getBusinessDate().toString();
        int maxRewarded = "STD_PHYSICAL".equals(slot.getSlotType()) ? 5 : 1;
        int completed = 0;
        int freeRemaining = 0;
        int unlockableRemaining = 0;
        boolean free012Consumed = true;
        boolean e3Locked = false;
        boolean e3Consumed = false;
        boolean e4Locked = false;

        List<EmbeddedEntitlement> entitlements = slot.getEntitlements() != null ? slot.getEntitlements() : List.of();
        for (EmbeddedEntitlement e : entitlements) {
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
                || day.getDailyDurationUsedSec() >= dailyDurationCapSec;

        return new PracticeQuotaDto(
                businessDate,
                slot.getSlotId(),
                maxRewarded,
                completed,
                freeRemaining,
                unlockableRemaining,
                nextUnlockIdx,
                day.getDailyDurationUsedSec(),
                dailyDurationCapSec,
                exhausted
        );
    }

    public RewardEntitlementDto toEntitlementDto(UUID missionDayId, String slotId, EmbeddedEntitlement e) {
        return new RewardEntitlementDto(
                e.getEntitlementId(),
                missionDayId,
                slotId,
                e.getEntitlementIndex(),
                e.getSource(),
                e.getStatus(),
                e.getUnlockProofId(),
                e.getReservedAttemptId(),
                e.getConsumedAttemptId()
        );
    }

    public DailyMissionSlotDto toSlotDto(UUID missionDayId, EmbeddedSlot slot) {
        List<RewardEntitlementDto> entDtos = slot.getEntitlements() != null
                ? slot.getEntitlements().stream().map(e -> toEntitlementDto(missionDayId, slot.getSlotId(), e)).toList()
                : List.of();
        String title = null;
        String body = null;
        Map<String, DifficultyTargetDto> difficultyProfiles = null;
        if (slot.getTemplateId() != null) {
            List<GameContentCatalog> candidates = catalogRepo.findMissionTemplateByCodeAndVersion(
                    slot.getTemplateId(), slot.getTemplateVersion());
            if (!candidates.isEmpty()) {
                GameContentCatalog tpl = candidates.get(0);
                title = tpl.getTitle();
                body = tpl.getBody();
                JsonNode profilesNode = readSpec(tpl).path("difficultyProfiles");
                if (profilesNode.isObject()) {
                    Map<String, DifficultyTargetDto> map = new LinkedHashMap<>();
                    profilesNode.fields().forEachRemaining(entry -> {
                        JsonNode p = entry.getValue();
                        Integer targetCount = p.hasNonNull("targetCount") ? p.get("targetCount").asInt() : null;
                        Integer timeLimitSec = p.hasNonNull("timeLimitSec") ? p.get("timeLimitSec").asInt() : null;
                        map.put(entry.getKey(), new DifficultyTargetDto(targetCount, timeLimitSec));
                    });
                    if (!map.isEmpty()) {
                        difficultyProfiles = map;
                    }
                }
            }
        }
        return new DailyMissionSlotDto(
                missionDayId,
                slot.getSlotId(),
                slot.getSlotType(),
                slot.getTemplateId(),
                slot.getTemplateVersion(),
                slot.getPlayableDifficulty(),
                slot.getUnlockedDifficultyMax(),
                slot.getState(),
                slot.getFirstCompletedAt(),
                entDtos,
                slot.isEligible(),
                slot.getIneligibleReason(),
                slot.getFallbackTemplateId(),
                title,
                body,
                difficultyProfiles
        );
    }

    public MissionAttemptDto toAttemptDto(GameActivityRecord attempt) {
        ObjectNode payload = readPayload(attempt);
        AttemptLeaseDto lease = new AttemptLeaseDto(
                attempt.getLeaseToken(),
                attempt.getDeviceId(),
                DEFAULT_LEASE_TTL_SECONDS,
                attempt.getLeaseExpiresAt(),
                attempt.getVersion()
        );
        return new MissionAttemptDto(
                attempt.getId(),
                attempt.getMissionDayId(),
                attempt.getSlotId(),
                attempt.getEntitlementIndex() != null ? attempt.getEntitlementIndex() : 0,
                attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty(),
                payload.path("challengeMode").asText(null),
                payload.path("motionId").asText(null),
                payload.path("algorithmVersion").asText(null),
                attempt.getStatus(),
                lease,
                attempt.getStartedAt(),
                attempt.getSubmittedAt(),
                payload.path("accountedElapsedMs").asLong(0L),
                payload.path("retryCount").asInt(0)
        );
    }
}
