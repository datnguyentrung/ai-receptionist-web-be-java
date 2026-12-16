package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.AttemptLeaseConflictException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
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
public class V7MissionAttemptService {

    private final GameMissionAssignmentRepository assignmentRepo;
    private final GameMissionAttemptRepository attemptRepo;
    private final GameV7DailySlotRepository slotRepo;
    private final GameV7MissionEntitlementRepository entitlementRepo;
    private final GameV7MissionTemplateRepository templateRepo;
    private final V7MissionSupport support;
    private final V7ExperimentalFeatureFlagsService flagsService;
    private final V7MissionRewardDelegate rewardDelegate;

    @Transactional
    public GetActiveAttemptResponse getActiveAttempt(UUID tenantId, UUID studentId) {
        Instant now = Instant.now();
        support.sweepExpiredAttempts(tenantId, studentId, now);

        List<GameMissionAttempt> active = attemptRepo.findByTenantIdAndStudentIdAndStatusIn(
                tenantId, studentId, List.of("CREATED", "ACTIVE"));
        if (active.isEmpty()) {
            return new GetActiveAttemptResponse(null, null);
        }
        GameMissionAttempt attempt = active.get(0);
        GameV7MissionTemplate tpl = findTemplate(tenantId, attempt.getTemplateId(),
                attempt.getTemplateVersion() != null ? attempt.getTemplateVersion() : 1);
        ChallengeConfigDto config = support.buildChallengeConfig(tpl, attempt.getDifficulty());
        return new GetActiveAttemptResponse(support.toAttemptDto(attempt), config);
    }

    @Transactional
    public StartMissionAttemptResponse startAttempt(
            UUID tenantId, UUID studentId, StartMissionAttemptRequest request) {
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            Optional<GameMissionAttempt> replay = attemptRepo.findByTenantIdAndStudentIdAndIdempotencyKey(
                    tenantId, studentId, request.idempotencyKey());
            if (replay.isPresent()) {
                GameMissionAttempt existing = replay.get();
                GameV7MissionTemplate tpl = findTemplate(tenantId, existing.getTemplateId(),
                        existing.getTemplateVersion() != null ? existing.getTemplateVersion() : 1);
                GameV7MissionEntitlement ent = entitlementRepo.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                        existing.getAssignmentId(), existing.getSlotId(), existing.getEntitlementIndex()).orElseThrow();
                return new StartMissionAttemptResponse(
                        support.toAttemptDto(existing),
                        support.buildChallengeConfig(tpl, existing.getDifficulty()),
                        support.toEntitlementDto(ent)
                );
            }
        }

        Instant now = Instant.now();
        LocalDate today = LocalDate.now(V7MissionSupport.VN_ZONE);
        support.sweepExpiredAttempts(tenantId, studentId, now);

        // Enforce single active unexpired lease across devices
        List<GameMissionAttempt> activeAttempts = attemptRepo.findByTenantIdAndStudentIdAndStatusIn(
                tenantId, studentId, List.of("CREATED", "ACTIVE"));
        if (!activeAttempts.isEmpty()) {
            GameMissionAttempt active = activeAttempts.get(0);
            throw new AttemptLeaseConflictException(
                    active.getId(),
                    active.getDeviceId() != null ? active.getDeviceId() : "unknown",
                    active.getLeaseExpiresAt()
            );
        }

        GameMissionAssignment assignment = assignmentRepo.findById(request.dailyAssignmentId())
                .filter(a -> tenantId.equals(a.getTenantId()) && studentId.equals(a.getStudentId()))
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "Daily assignment not found."));

        LocalDate assignDate = assignment.getBusinessDate() != null ? assignment.getBusinessDate() : assignment.getLocalDate();
        if (!today.equals(assignDate)) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Assignment is not for current business date.");
        }
        if (assignment.getVersion() != request.expectedRevision()) {
            throw new ApiException(GameErrorCode.REVISION_CONFLICT);
        }

        if (assignment.getDailyDurationUsedSec() >= flagsService.getDailyDurationCapSec()) {
            throw new ApiException(GameErrorCode.DAILY_QUOTA_EXHAUSTED);
        }

        GameV7DailySlot slot = slotRepo.findByDailyAssignmentIdAndSlotId(assignment.getId(), request.slotId())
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

        GameV7MissionEntitlement entitlement = entitlementRepo.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                        assignment.getId(), slot.getSlotId(), request.entitlementIndex())
                .orElseThrow(() -> new ApiException(GameErrorCode.ENTITLEMENT_NOT_AVAILABLE));

        if (!"AVAILABLE".equals(entitlement.getStatus())) {
            throw new ApiException(GameErrorCode.ENTITLEMENT_NOT_AVAILABLE,
                    "Entitlement status is " + entitlement.getStatus());
        }

        GameV7MissionTemplate template = findTemplate(tenantId, slot.getTemplateId(), slot.getTemplateVersion());
        if (!flagsService.allowsTemplate(template) || !"AI_CAMERA".equals(template.getVerificationKind())
                || !support.readJsonNode(template.getDifficultyProfilesJson()).has(requestedDiff)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Motion or difficulty is unavailable.");
        }
        ChallengeConfigDto challengeConfig = support.buildChallengeConfig(template, requestedDiff);

        UUID attemptId = UUID.randomUUID();
        Instant leaseExpiresAt = now.plusSeconds(V7MissionSupport.DEFAULT_LEASE_TTL_SECONDS);

        GameMissionAttempt attempt = new GameMissionAttempt();
        attempt.setId(attemptId);
        attempt.setTenantId(tenantId);
        attempt.setStudentId(studentId);
        attempt.setAssignmentId(assignment.getId());
        attempt.setSlotId(slot.getSlotId());
        attempt.setEntitlementIndex(entitlement.getEntitlementIndex());
        attempt.setTemplateId(template.getTemplateId());
        attempt.setTemplateVersion(template.getTemplateVersion());
        attempt.setDifficulty(requestedDiff);
        attempt.setChallengeMode(challengeConfig.mode());
        attempt.setMotionId(challengeConfig.motionId());
        attempt.setAlgorithmVersion(challengeConfig.algorithmVersion());
        attempt.setStatus("ACTIVE");
        attempt.setOutcome("IN_PROGRESS");
        attempt.setLeaseToken(UUID.randomUUID().toString());
        attempt.setDeviceId(request.deviceId());
        attempt.setLeaseExpiresAt(leaseExpiresAt);
        attempt.setExpiresAt(now.plusSeconds(challengeConfig.maxDurationSec() + V7MissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setRevision(1);
        attempt.setStartedAt(now);
        attempt.setAccountedElapsedMs(0L);
        attempt.setRetryCount(0);
        attempt.setNonce(UUID.randomUUID().toString());
        attempt.setIdempotencyKey(request.idempotencyKey());
        attemptRepo.save(attempt);

        entitlement.setStatus("RESERVED");
        entitlement.setReservedAttemptId(attemptId);
        entitlement.setUpdatedAt(now);
        entitlementRepo.save(entitlement);

        slot.setState("ATTEMPTING");
        slot.setUpdatedAt(now);
        slotRepo.save(slot);

        return new StartMissionAttemptResponse(
                support.toAttemptDto(attempt),
                challengeConfig,
                support.toEntitlementDto(entitlement)
        );
    }

    @Transactional
    public HeartbeatMissionAttemptResponse heartbeat(
            UUID tenantId, UUID studentId, UUID attemptId, HeartbeatMissionAttemptRequest request) {
        GameMissionAttempt attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        validateLease(attempt, request.leaseToken(), request.deviceId());

        Instant now = Instant.now();
        if ("EXPIRED".equals(attempt.getStatus())
                || (attempt.getLeaseExpiresAt() != null && now.isAfter(attempt.getLeaseExpiresAt()))) {
            support.expireAttemptInternal(attempt, request.clientElapsedMs(), now);
            return new HeartbeatMissionAttemptResponse(
                    attempt.getId(),
                    support.toAttemptDto(attempt).lease(),
                    attempt.getAccountedElapsedMs(),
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
        attempt.setAccountedElapsedMs(accounted);
        attempt.setLeaseExpiresAt(now.plusSeconds(V7MissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setRevision(attempt.getRevision() + 1);
        attemptRepo.save(attempt);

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
        GameMissionAttempt attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        if (!request.idempotencyKey().equals(attempt.getIdempotencyKey())) {
            validateLease(attempt, request.leaseToken(), request.deviceId());
        }
        return rewardDelegate.verifyAndRewardAttempt(tenantId, studentId, attemptId, request);
    }

    @Transactional
    public RetryMissionAttemptResponse retry(
            UUID tenantId, UUID studentId, UUID attemptId, RetryMissionAttemptRequest request) {
        GameMissionAttempt attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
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
        attempt.setAccountedElapsedMs(accounted);
        attempt.setRetryCount(attempt.getRetryCount() + 1);
        attempt.setLeaseExpiresAt(now.plusSeconds(V7MissionSupport.DEFAULT_LEASE_TTL_SECONDS));
        attempt.setRevision(attempt.getRevision() + 1);
        attemptRepo.save(attempt);

        return new RetryMissionAttemptResponse(support.toAttemptDto(attempt));
    }

    @Transactional
    public CancelMissionAttemptResponse cancel(
            UUID tenantId, UUID studentId, UUID attemptId, CancelMissionAttemptRequest request) {
        GameMissionAttempt attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        if ("CANCELLED".equals(attempt.getStatus())) {
            return new CancelMissionAttemptResponse(
                    attempt.getId(), "CANCELLED", attempt.getAccountedElapsedMs(), false);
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
        long newAccounted = support.computeCappedElapsedMs(attempt, request.clientElapsedMs(), maxDurationSec, now);
        long deltaMs = Math.max(0L, newAccounted - attempt.getAccountedElapsedMs());

        attempt.setStatus("CANCELLED");
        attempt.setOutcome("CANCELLED");
        attempt.setVerificationReason(request.reason());
        attempt.setFinishedAt(now);
        attempt.setAccountedElapsedMs(newAccounted);
        attempt.setRevision(attempt.getRevision() + 1);
        attemptRepo.save(attempt);

        boolean released = support.releaseReservedEntitlement(attempt, now);
        support.accountDurationDelta(attempt.getAssignmentId(), deltaMs);

        return new CancelMissionAttemptResponse(attempt.getId(), "CANCELLED", newAccounted, released);
    }

    @Transactional
    public ExpireMissionAttemptResponse expire(
            UUID tenantId, UUID studentId, UUID attemptId, ExpireMissionAttemptRequest request) {
        GameMissionAttempt attempt = loadOwnedAttempt(tenantId, studentId, attemptId);
        if ("EXPIRED".equals(attempt.getStatus())) {
            return new ExpireMissionAttemptResponse(
                    attempt.getId(), "EXPIRED", attempt.getAccountedElapsedMs(), false);
        }
        if (!"ACTIVE".equals(attempt.getStatus()) && !"CREATED".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Expire not allowed in status " + attempt.getStatus());
        }

        Long clientElapsed = request != null ? request.clientElapsedMs() : null;
        boolean released = support.expireAttemptInternal(attempt, clientElapsed, Instant.now());

        return new ExpireMissionAttemptResponse(
                attempt.getId(), "EXPIRED", attempt.getAccountedElapsedMs(), released);
    }

    private GameMissionAttempt loadOwnedAttempt(UUID tenantId, UUID studentId, UUID attemptId) {
        return attemptRepo.findByIdAndTenantIdAndStudentId(attemptId, tenantId, studentId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND));
    }

    private void validateLease(GameMissionAttempt attempt, String leaseToken, String deviceId) {
        if (attempt.getLeaseToken() == null || !attempt.getLeaseToken().equals(leaseToken)
                || attempt.getDeviceId() == null || !attempt.getDeviceId().equals(deviceId)) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Invalid leaseToken or deviceId.");
        }
    }

    private GameV7MissionTemplate findTemplate(UUID tenantId, String templateId, int templateVersion) {
        List<GameV7MissionTemplate> candidates = templateRepo.findByTemplateIdAndVersionForTenant(
                tenantId, templateId, templateVersion);
        if (!candidates.isEmpty()) {
            return candidates.get(0);
        }
        return templateRepo.findFirstByTemplateIdAndReleasedTrueOrderByTemplateVersionDesc(templateId)
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND,
                        "Template not found: " + templateId));
    }
}
