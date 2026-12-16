package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.AttemptLeaseConflictException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GameMissionAttemptService {

    private final GameMissionDayRepository missionDayRepo;
    private final GameActivityRecordRepository activityRepo;
    private final GameContentCatalogRepository catalogRepo;
    private final GameMissionSupport support;
    private final GameExperimentalFeatureFlagsService flagsService;
    private final GameMissionRewardDelegate rewardDelegate;
    private final ObjectMapper objectMapper;

    @Transactional
    public GetActiveAttemptResponse getActiveAttempt(UUID tenantId, UUID studentId) {
        Instant now = Instant.now();
        support.sweepExpiredAttempts(tenantId, studentId, now);

        List<GameActivityRecord> active = activityRepo.findByTenantIdAndStudentIdAndActivityTypeAndStatusIn(
                tenantId, studentId, GameActivityRecord.TYPE_MISSION, List.of("CREATED", "ACTIVE"));
        if (active.isEmpty()) {
            return new GetActiveAttemptResponse(null, null);
        }
        GameActivityRecord attempt = active.get(0);
        GameContentCatalog tpl = findTemplate(tenantId, attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1);
        ChallengeConfigDto config = support.buildChallengeConfig(tpl, attempt.getDifficulty());
        return new GetActiveAttemptResponse(support.toAttemptDto(attempt), config);
    }

    @Transactional
    public StartMissionAttemptResponse startAttempt(
            UUID tenantId, UUID studentId, StartMissionAttemptRequest request) {
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            Optional<GameActivityRecord> replay = activityRepo.findByTenantIdAndStudentIdAndActivityTypeAndIdempotencyKey(
                    tenantId, studentId, GameActivityRecord.TYPE_MISSION, request.idempotencyKey());
            if (replay.isPresent()) {
                GameActivityRecord existing = replay.get();
                GameContentCatalog tpl = findTemplate(tenantId, existing.getTemplateId(),
                        existing.getTemplateVersion() != null ? existing.getTemplateVersion() : 1);
                GameMissionDay day = missionDayRepo.findById(existing.getMissionDayId()).orElseThrow();
                EmbeddedSlot slot = support.findSlot(support.readSlots(day), existing.getSlotId()).orElseThrow();
                EmbeddedEntitlement ent = support.findEntitlement(slot, existing.getEntitlementIndex()).orElseThrow();
                return new StartMissionAttemptResponse(
                        support.toAttemptDto(existing),
                        support.buildChallengeConfig(tpl, existing.getDifficulty()),
                        support.toEntitlementDto(day.getId(), slot.getSlotId(), ent)
                );
            }
        }

        Instant now = Instant.now();
        LocalDate today = LocalDate.now(GameMissionSupport.VN_ZONE);

        // Lock mission day first so concurrent starts from multiple devices serialize cleanly
        GameMissionDay day = missionDayRepo.findByIdForUpdate(request.dailyAssignmentId())
                .or(() -> missionDayRepo.findById(request.dailyAssignmentId()))
                .filter(d -> tenantId.equals(d.getTenantId()) && studentId.equals(d.getStudentId()))
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "Daily assignment not found."));

        support.sweepExpiredAttempts(tenantId, studentId, now);

        // Enforce single active unexpired lease across devices
        List<GameActivityRecord> activeAttempts = activityRepo.findByTenantIdAndStudentIdAndActivityTypeAndStatusIn(
                tenantId, studentId, GameActivityRecord.TYPE_MISSION, List.of("CREATED", "ACTIVE"));
        if (!activeAttempts.isEmpty()) {
            GameActivityRecord active = activeAttempts.get(0);
            throw new AttemptLeaseConflictException(
                    active.getId(),
                    active.getDeviceId() != null ? active.getDeviceId() : "unknown",
                    active.getLeaseExpiresAt()
            );
        }

        if (!today.equals(day.getBusinessDate())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Assignment is not for current business date.");
        }
        if (day.getVersion() != request.expectedRevision()) {
            throw new ApiException(GameErrorCode.REVISION_CONFLICT);
        }
        if (day.getDailyDurationUsedSec() >= flagsService.getDailyDurationCapSec()) {
            throw new ApiException(GameErrorCode.DAILY_QUOTA_EXHAUSTED);
        }

        List<EmbeddedSlot> slots = support.readSlots(day);
        EmbeddedSlot slot = support.findSlot(slots, request.slotId())
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND));

        if (!slot.isEligible()) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Slot is not eligible: " + slot.getIneligibleReason());
        }

        String requestedDiff = request.difficulty() != null ? request.difficulty() : slot.getPlayableDifficulty();
        if (support.difficultyRank(requestedDiff) == 0
                || support.difficultyRank(requestedDiff) > support.difficultyRank(slot.getUnlockedDifficultyMax())) {
            throw new ApiException(GameErrorCode.DIFFICULTY_LOCKED);
        }

        EmbeddedEntitlement entitlement = support.findEntitlement(slot, request.entitlementIndex())
                .orElseThrow(() -> new ApiException(GameErrorCode.ENTITLEMENT_NOT_AVAILABLE));

        if (!"AVAILABLE".equals(entitlement.getStatus())) {
            throw new ApiException(GameErrorCode.ENTITLEMENT_NOT_AVAILABLE,
                    "Entitlement status is " + entitlement.getStatus());
        }

        GameContentCatalog template = findTemplate(tenantId, slot.getTemplateId(), slot.getTemplateVersion());
        JsonNode spec = support.readSpec(template);
        if (!flagsService.allowsTemplate(template)
                || !"AI_CAMERA".equals(spec.path("verificationKind").asText(""))
                || !spec.path("difficultyProfiles").has(requestedDiff)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Motion or difficulty is unavailable.");
        }
        ChallengeConfigDto challengeConfig = support.buildChallengeConfig(template, requestedDiff);

        UUID attemptId = UUID.randomUUID();
        Instant leaseExpiresAt = now.plusSeconds(GameMissionSupport.DEFAULT_LEASE_TTL_SECONDS);

        GameActivityRecord attempt = new GameActivityRecord();
        attempt.setId(attemptId);
        attempt.setTenantId(tenantId);
        attempt.setStudentId(studentId);
        attempt.setMissionDayId(day.getId());
        attempt.setActivityType(GameActivityRecord.TYPE_MISSION);
        attempt.setSlotId(slot.getSlotId());
        attempt.setEntitlementIndex(entitlement.getEntitlementIndex());
        attempt.setTemplateId(template.getCode());
        attempt.setTemplateVersion(template.getContentVersion());
        attempt.setDifficulty(requestedDiff);
        attempt.setStatus("ACTIVE");
        attempt.setOutcome("IN_PROGRESS");
        attempt.setLeaseToken(UUID.randomUUID().toString());
        attempt.setDeviceId(request.deviceId());
        attempt.setLeaseExpiresAt(leaseExpiresAt);
        attempt.setExpiresAt(now.plusSeconds(challengeConfig.maxDurationSec() + GameMissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setVersion(1);
        attempt.setStartedAt(now);
        attempt.setIdempotencyKey(request.idempotencyKey());

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("nonce", UUID.randomUUID().toString());
        payload.put("lastSeq", 0);
        payload.put("validReps", 0);
        payload.put("challengeMode", challengeConfig.mode());
        payload.put("motionId", challengeConfig.motionId());
        payload.put("algorithmVersion", challengeConfig.algorithmVersion());
        payload.put("accountedElapsedMs", 0L);
        payload.put("retryCount", 0);
        payload.put("validCount", 0);
        payload.put("missCount", 0);
        payload.put("maxCombo", 0);
        support.writePayload(attempt, payload);
        activityRepo.save(attempt);

        entitlement.setStatus("RESERVED");
        entitlement.setReservedAttemptId(attemptId);
        slot.setState("ATTEMPTING");
        support.writeSlots(day, slots);
        missionDayRepo.save(day);

        return new StartMissionAttemptResponse(
                support.toAttemptDto(attempt),
                challengeConfig,
                support.toEntitlementDto(day.getId(), slot.getSlotId(), entitlement)
        );
    }

    @Transactional
    public HeartbeatMissionAttemptResponse heartbeat(
            UUID tenantId, UUID studentId, UUID attemptId, HeartbeatMissionAttemptRequest request) {
        GameActivityRecord attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        validateLease(attempt, request.leaseToken(), request.deviceId());

        Instant now = Instant.now();
        if ("EXPIRED".equals(attempt.getStatus())
                || (attempt.getLeaseExpiresAt() != null && now.isAfter(attempt.getLeaseExpiresAt()))) {
            support.expireAttemptInternal(attempt, request.clientElapsedMs(), now);
            return new HeartbeatMissionAttemptResponse(
                    attempt.getId(),
                    support.toAttemptDto(attempt).lease(),
                    support.readPayload(attempt).path("accountedElapsedMs").asLong(0L),
                    true
            );
        }

        if (!"ACTIVE".equals(attempt.getStatus()) && !"CREATED".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Heartbeat not allowed in status " + attempt.getStatus());
        }

        int maxDurationSec = support.resolveMaxDurationSec(
                tenantId, attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty());
        long accounted = support.computeCappedElapsedMs(attempt, request.clientElapsedMs(), maxDurationSec, now);
        ObjectNode payload = support.readPayload(attempt);
        payload.put("accountedElapsedMs", accounted);
        support.writePayload(attempt, payload);
        attempt.setLeaseExpiresAt(now.plusSeconds(GameMissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setVersion(attempt.getVersion() + 1);
        activityRepo.save(attempt);

        return new HeartbeatMissionAttemptResponse(
                attempt.getId(),
                support.toAttemptDto(attempt).lease(),
                accounted,
                false
        );
    }

    @Transactional
    public FinishMissionAttemptResponse finish(
            UUID tenantId, UUID studentId, UUID attemptId, FinishMissionAttemptRequest request) {
        GameActivityRecord attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        if (!request.idempotencyKey().equals(attempt.getIdempotencyKey())) {
            validateLease(attempt, request.leaseToken(), request.deviceId());
        }
        return rewardDelegate.verifyAndRewardAttempt(tenantId, studentId, attemptId, request);
    }

    @Transactional
    public RetryMissionAttemptResponse retry(
            UUID tenantId, UUID studentId, UUID attemptId, RetryMissionAttemptRequest request) {
        GameActivityRecord attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        validateLease(attempt, request.leaseToken(), request.deviceId());

        Instant now = Instant.now();
        if (attempt.getLeaseExpiresAt() != null && now.isAfter(attempt.getLeaseExpiresAt())) {
            support.expireAttemptInternal(attempt, request.clientElapsedMs(), now);
            throw new ApiException(GameErrorCode.ATTEMPT_EXPIRED);
        }
        if (!"ACTIVE".equals(attempt.getStatus()) && !"CREATED".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Retry not allowed in status " + attempt.getStatus());
        }

        int maxDurationSec = support.resolveMaxDurationSec(
                tenantId, attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty());
        long accounted = support.computeCappedElapsedMs(attempt, request.clientElapsedMs(), maxDurationSec, now);
        ObjectNode payload = support.readPayload(attempt);
        payload.put("accountedElapsedMs", accounted);
        payload.put("retryCount", payload.path("retryCount").asInt(0) + 1);
        support.writePayload(attempt, payload);
        attempt.setLeaseExpiresAt(now.plusSeconds(GameMissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setVersion(attempt.getVersion() + 1);
        activityRepo.save(attempt);

        return new RetryMissionAttemptResponse(support.toAttemptDto(attempt));
    }

    @Transactional
    public CancelMissionAttemptResponse cancel(
            UUID tenantId, UUID studentId, UUID attemptId, CancelMissionAttemptRequest request) {
        GameActivityRecord attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        ObjectNode payload = support.readPayload(attempt);
        if ("CANCELLED".equals(attempt.getStatus())) {
            return new CancelMissionAttemptResponse(
                    attempt.getId(), "CANCELLED", payload.path("accountedElapsedMs").asLong(0L), false);
        }
        validateLease(attempt, request.leaseToken(), request.deviceId());
        if (!"ACTIVE".equals(attempt.getStatus()) && !"CREATED".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Cancel not allowed in status " + attempt.getStatus());
        }

        Instant now = Instant.now();
        int maxDurationSec = support.resolveMaxDurationSec(
                tenantId, attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1,
                attempt.getDifficulty());
        long prevAccounted = payload.path("accountedElapsedMs").asLong(0L);
        long newAccounted = support.computeCappedElapsedMs(attempt, request.clientElapsedMs(), maxDurationSec, now);
        long deltaMs = Math.max(0L, newAccounted - prevAccounted);

        attempt.setStatus("CANCELLED");
        attempt.setOutcome("CANCELLED");
        attempt.setFinishedAt(now);
        payload.put("verificationReason", request.reason());
        payload.put("accountedElapsedMs", newAccounted);
        support.writePayload(attempt, payload);
        attempt.setVersion(attempt.getVersion() + 1);
        activityRepo.save(attempt);

        boolean released = support.releaseReservedEntitlement(attempt, now);
        support.accountDurationDelta(attempt.getMissionDayId(), deltaMs);

        return new CancelMissionAttemptResponse(attempt.getId(), "CANCELLED", newAccounted, released);
    }

    @Transactional
    public ExpireMissionAttemptResponse expire(
            UUID tenantId, UUID studentId, UUID attemptId, ExpireMissionAttemptRequest request) {
        GameActivityRecord attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        if ("EXPIRED".equals(attempt.getStatus())) {
            return new ExpireMissionAttemptResponse(
                    attempt.getId(), "EXPIRED", support.readPayload(attempt).path("accountedElapsedMs").asLong(0L), false);
        }
        if (!"ACTIVE".equals(attempt.getStatus()) && !"CREATED".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Expire not allowed in status " + attempt.getStatus());
        }

        Long clientElapsed = request != null ? request.clientElapsedMs() : null;
        boolean released = support.expireAttemptInternal(attempt, clientElapsed, Instant.now());

        return new ExpireMissionAttemptResponse(
                attempt.getId(), "EXPIRED", support.readPayload(attempt).path("accountedElapsedMs").asLong(0L), released);
    }

    private GameActivityRecord loadOwnedAttempt(UUID tenantId, UUID studentId, UUID attemptId) {
        return activityRepo.findByIdAndTenantIdAndStudentIdAndActivityType(
                        attemptId, tenantId, studentId, GameActivityRecord.TYPE_MISSION)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND));
    }

    private void validateLease(GameActivityRecord attempt, String leaseToken, String deviceId) {
        if (attempt.getLeaseToken() == null || !attempt.getLeaseToken().equals(leaseToken)
                || attempt.getDeviceId() == null || !attempt.getDeviceId().equals(deviceId)) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Invalid leaseToken or deviceId.");
        }
    }

    private GameContentCatalog findTemplate(UUID tenantId, String templateId, int templateVersion) {
        List<GameContentCatalog> candidates = catalogRepo.findMissionTemplateByCodeAndVersionForTenant(
                tenantId, templateId, templateVersion);
        if (!candidates.isEmpty()) {
            return candidates.get(0);
        }
        return catalogRepo.findFirstByContentTypeAndCodeAndStatusOrderByContentVersionDesc(
                        GameContentCatalog.TYPE_MISSION_TEMPLATE, templateId, "RELEASED")
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND,
                        "Template not found: " + templateId));
    }
}
