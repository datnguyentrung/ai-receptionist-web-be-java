package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GameQuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GameQuizReviewQueueRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GameQuizEngineService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> VALID_PURPOSES = Set.of("DAILY", "PRACTICE", "UNLOCK");
    private static final Set<String> VALID_MODES = Set.of("COUNT", "TIME", "SURVIVAL", "COMBO");
    private static final int UNLOCK_QUESTION_COUNT = 3;
    private static final int DEFAULT_QUIZ_QUESTION_COUNT = 3;

    private final GameQuizBankService quizBankService;
    private final GameActivityRecordRepository activityRepository;
    private final GameContentCatalogRepository catalogRepository;
    private final GameQuizReviewQueueRepository reviewQueueRepository;
    private final GameMissionDayRepository missionDayRepository;
    private final GameMissionSupport support;
    private final ObjectProvider<GameDailyQuizRewardDelegate> dailyQuizRewardDelegateProvider;
    private final ObjectMapper objectMapper;

    @Transactional
    public StartQuizSessionResponse startSession(UUID tenantId, UUID studentId, StartQuizSessionRequest req) {
        if (req == null || !VALID_PURPOSES.contains(req.purpose()) || !VALID_MODES.contains(req.mode())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid quiz purpose or mode");
        }

        if ("UNLOCK".equals(req.purpose())) {
            if (!"TKD_KNOWLEDGE".equals(req.group())) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "UNLOCK quiz requires TKD_KNOWLEDGE group");
            }
            validateUnlockGate(tenantId, studentId, req.dailyAssignmentId(), req.targetSlotId(), req.targetEntitlementIndex());
        } else if ("DAILY".equals(req.purpose())) {
            if (req.dailyAssignmentId() == null || req.targetSlotId() == null || req.targetSlotId().isBlank()) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "dailyAssignmentId and targetSlotId are required for DAILY quiz");
            }
            GameMissionDay day = missionDayRepository.findById(req.dailyAssignmentId())
                    .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Daily slot not found"));
            if (!tenantId.equals(day.getTenantId()) || !studentId.equals(day.getStudentId())) {
                throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Slot ownership mismatch");
            }
            EmbeddedSlot slot = support.findSlot(support.readSlots(day), req.targetSlotId())
                    .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Daily slot not found"));
            if (!"STD_KNOWLEDGE".equals(slot.getSlotType()) || !req.group().equals(slot.getMissionGroup()) || !slot.isEligible()) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Target slot is not STD_KNOWLEDGE");
            }
        }

        List<GameContentCatalog> pool = new ArrayList<>(
                quizBankService.getApprovedPool(tenantId, req.group(), req.difficulty()));
        if ("UNLOCK".equals(req.purpose()) && pool.size() < UNLOCK_QUESTION_COUNT) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "Insufficient APPROVED TKD_KNOWLEDGE questions for UNLOCK quiz (need " + UNLOCK_QUESTION_COUNT + ")");
        }
        if (pool.isEmpty()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "No APPROVED questions available for group " + req.group());
        }

        Collections.shuffle(pool);
        int count = "UNLOCK".equals(req.purpose())
                ? UNLOCK_QUESTION_COUNT
                : Math.min(DEFAULT_QUIZ_QUESTION_COUNT, pool.size());
        List<GameContentCatalog> selected = pool.subList(0, count);

        List<UUID> selectedIds = selected.stream().map(GameContentCatalog::getId).toList();
        GameActivityRecord attempt = new GameActivityRecord();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(tenantId);
        attempt.setStudentId(studentId);
        attempt.setMissionDayId(req.dailyAssignmentId());
        attempt.setActivityType(GameActivityRecord.TYPE_QUIZ);
        attempt.setSlotId(req.targetSlotId());
        attempt.setEntitlementIndex(req.targetEntitlementIndex());
        attempt.setStatus("IN_PROGRESS");
        attempt.setScore(0);
        attempt.setPassed(false);
        attempt.setStartedAt(Instant.now());
        attempt.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("purpose", req.purpose());
        payload.put("mode", req.mode());
        payload.put("groupName", req.group());
        payload.put("questionVersion", 1);
        payload.put("totalQuestions", selected.size());
        payload.put("correctCount", 0);
        payload.set("questionIds", objectMapper.valueToTree(selectedIds));
        support.writePayload(attempt, payload);

        activityRepository.save(attempt);

        List<QuizQuestionItem> items = selected.stream().map(this::toPublicQuestionItem).toList();
        QuizSessionDto sessionDto = toSessionDto(attempt, items);
        return new StartQuizSessionResponse(sessionDto);
    }

    @Transactional
    public SubmitQuizSessionResponse submitSession(
            UUID tenantId,
            UUID studentId,
            UUID quizSessionId,
            SubmitQuizSessionRequest req
    ) {
        if (req == null) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Submission payload is required");
        }

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<GameActivityRecord> existingByKey = activityRepository
                    .findByTenantIdAndStudentIdAndActivityTypeAndIdempotencyKey(
                            tenantId, studentId, GameActivityRecord.TYPE_QUIZ, req.idempotencyKey());
            if (existingByKey.isPresent()) {
                return buildIdempotentReplayResponse(existingByKey.get());
            }
        }

        GameActivityRecord attempt = activityRepository
                .findByIdAndTenantIdAndStudentIdAndActivityType(quizSessionId, tenantId, studentId, GameActivityRecord.TYPE_QUIZ)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Quiz session not found: " + quizSessionId));

        if (!"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Quiz session already finalized with status " + attempt.getStatus());
        }

        ObjectNode payload = support.readPayload(attempt);
        String purpose = payload.path("purpose").asText("PRACTICE");
        String groupName = payload.path("groupName").asText("TKD_KNOWLEDGE");
        List<UUID> questionIds = readUuidList(payload.path("questionIds"));

        Map<UUID, GameContentCatalog> questionMap = new HashMap<>();
        catalogRepository.findAllById(questionIds).forEach(q -> questionMap.put(q.getId(), q));

        Map<UUID, QuizAnswerSubmission> submissionMap = new HashMap<>();
        if (req.answers() != null) {
            for (QuizAnswerSubmission ans : req.answers()) {
                if (ans.questionId() != null) {
                    submissionMap.put(ans.questionId(), ans);
                }
            }
        }

        int score = 0;
        List<QuizQuestionFeedback> feedbackList = new ArrayList<>();
        List<QuizQuestionItem> questionItems = new ArrayList<>();

        for (UUID qId : questionIds) {
            GameContentCatalog q = questionMap.get(qId);
            if (!quizBankService.canPlay(tenantId, groupName, q)) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Question no longer available");
            }
            questionItems.add(toPublicQuestionItem(q));

            QuizAnswerSubmission sub = submissionMap.get(qId);
            GradeResult graded = gradeQuestion(q, sub);
            if (graded.correct()) {
                score++;
                markMasteredIfInQueue(tenantId, studentId, qId);
            } else {
                enqueueWrongAnswer(tenantId, studentId, qId, attempt.getId());
            }
            String explanation = quizBankService.readSpec(q).path("explanation").asText("");
            feedbackList.add(new QuizQuestionFeedback(
                    qId,
                    graded.correct(),
                    graded.correctOptionId(),
                    explanation
            ));
        }

        int total = questionIds.size();
        boolean passed = switch (purpose) {
            case "UNLOCK" -> score == UNLOCK_QUESTION_COUNT && total == UNLOCK_QUESTION_COUNT;
            case "DAILY" -> total > 0 && score >= Math.max(1, (int) Math.ceil(total * 2.0 / 3.0));
            default -> total > 0 && score == total; // PRACTICE
        };

        attempt.setScore(score);
        attempt.setPassed(passed);
        attempt.setStatus(passed ? "PASSED" : "FAILED");
        attempt.setOutcome(passed ? "PASSED" : "FAILED");
        attempt.setSubmittedAt(Instant.now());
        attempt.setIdempotencyKey(req.idempotencyKey());
        attempt.setVersion(attempt.getVersion() + 1);

        payload.put("correctCount", score);
        payload.set("answers", objectMapper.valueToTree(req.answers() != null ? req.answers() : List.of()));
        payload.set("feedback", objectMapper.valueToTree(feedbackList));
        support.writePayload(attempt, payload);

        UnlockedEntitlementDto unlockedEntitlement = null;
        QuizRewardClaimDto rewardClaim = null;

        if ("UNLOCK".equals(purpose) && passed) {
            unlockedEntitlement = applyAtomicUnlock(tenantId, studentId, attempt);
        } else if ("DAILY".equals(purpose) && passed) {
            GameDailyQuizRewardDelegate rewardDelegate = dailyQuizRewardDelegateProvider.getIfAvailable();
            if (rewardDelegate != null) {
                LocalDate businessDate = attempt.getMissionDayId() != null
                        ? missionDayRepository.findById(attempt.getMissionDayId())
                        .map(GameMissionDay::getBusinessDate)
                        .orElseGet(() -> LocalDate.now(VN_ZONE))
                        : LocalDate.now(VN_ZONE);
                String idemKey = req.idempotencyKey() != null && !req.idempotencyKey().isBlank()
                        ? req.idempotencyKey()
                        : "QUIZ_" + attempt.getId();
                rewardClaim = rewardDelegate.grantDailyQuizReward(
                        tenantId, studentId, attempt.getMissionDayId(), attempt.getSlotId(), businessDate, idemKey);
            }
        }
        // PRACTICE grants 0 coins, 0 EXP, 0 stats by design.

        activityRepository.save(attempt);
        return new SubmitQuizSessionResponse(
                toSessionDto(attempt, questionItems),
                feedbackList,
                unlockedEntitlement,
                rewardClaim
        );
    }

    private record UnlockGateContext(GameMissionDay day, List<EmbeddedSlot> slots, EmbeddedSlot slot, EmbeddedEntitlement target) {}

    private UnlockGateContext validateUnlockGate(
            UUID tenantId,
            UUID studentId,
            UUID dailyAssignmentId,
            String targetSlotId,
            Integer targetEntitlementIndex
    ) {
        if (dailyAssignmentId == null || targetSlotId == null || targetSlotId.isBlank()
                || targetEntitlementIndex == null || (targetEntitlementIndex != 3 && targetEntitlementIndex != 4)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "UNLOCK quiz requires dailyAssignmentId, targetSlotId, and targetEntitlementIndex (3 or 4)");
        }

        GameMissionDay day = missionDayRepository.findById(dailyAssignmentId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Target slot not found"));
        if (!tenantId.equals(day.getTenantId()) || !studentId.equals(day.getStudentId())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Slot ownership mismatch");
        }
        List<EmbeddedSlot> slots = support.readSlots(day);
        EmbeddedSlot slot = support.findSlot(slots, targetSlotId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Target slot not found"));

        if (!"STD_PHYSICAL".equals(slot.getSlotType())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Quiz unlock is only supported for STD_PHYSICAL slots");
        }

        Map<Integer, EmbeddedEntitlement> byIndex = new HashMap<>();
        for (EmbeddedEntitlement e : slot.getEntitlements()) {
            byIndex.put(e.getEntitlementIndex(), e);
        }

        // Sequential gate: 0..2 must be CONSUMED before 3; 0..3 must be CONSUMED before 4
        for (int i = 0; i < targetEntitlementIndex; i++) {
            EmbeddedEntitlement prior = byIndex.get(i);
            if (prior == null || !"CONSUMED".equals(prior.getStatus())) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                        "Sequential unlock gate blocked: entitlement " + i + " must be CONSUMED before unlocking " + targetEntitlementIndex);
            }
        }

        EmbeddedEntitlement target = byIndex.get(targetEntitlementIndex);
        if (target == null || !"LOCKED".equals(target.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Target entitlement " + targetEntitlementIndex + " is not LOCKED");
        }
        return new UnlockGateContext(day, slots, slot, target);
    }

    private UnlockedEntitlementDto applyAtomicUnlock(UUID tenantId, UUID studentId, GameActivityRecord attempt) {
        UnlockGateContext ctx = validateUnlockGate(
                tenantId, studentId, attempt.getMissionDayId(), attempt.getSlotId(), attempt.getEntitlementIndex());
        UUID proofId = UUID.randomUUID();
        attempt.setUnlockProofId(proofId);

        ctx.target().setStatus("AVAILABLE");
        ctx.target().setUnlockProofId(proofId);
        support.writeSlots(ctx.day(), ctx.slots());
        missionDayRepository.save(ctx.day());

        return toUnlockedEntitlementDto(ctx.day().getId(), ctx.slot().getSlotId(), ctx.target());
    }

    private GradeResult gradeQuestion(GameContentCatalog q, QuizAnswerSubmission sub) {
        JsonNode spec = quizBankService.readSpec(q);
        String questionType = spec.path("questionType").asText("ABCD");
        JsonNode correctNode = spec.path("correctAnswer");
        if (sub == null) {
            return new GradeResult(false, "MATCHING".equals(questionType) ? null : correctNode.path("optionId").asText(null));
        }
        try {
            if ("MATCHING".equals(questionType)) {
                JsonNode pairsNode = correctNode.path("pairs");
                Map<String, String> expected = new HashMap<>();
                if (pairsNode.isArray()) {
                    for (JsonNode p : pairsNode) {
                        expected.put(p.path("leftId").asText(), p.path("rightId").asText());
                    }
                }
                if (sub.matchingSelections() == null || sub.matchingSelections().size() != expected.size()) {
                    return new GradeResult(false, null);
                }
                Map<String, String> actual = new HashMap<>();
                for (MatchingSelection sel : sub.matchingSelections()) {
                    actual.put(sel.leftId(), sel.rightId());
                }
                return new GradeResult(expected.equals(actual), null);
            } else {
                String expectedOptionId = correctNode.path("optionId").asText("");
                boolean ok = !expectedOptionId.isBlank() && expectedOptionId.equals(sub.selectedOptionId());
                return new GradeResult(ok, expectedOptionId);
            }
        } catch (Exception e) {
            return new GradeResult(false, null);
        }
    }

    private void enqueueWrongAnswer(UUID tenantId, UUID studentId, UUID questionId, UUID quizAttemptId) {
        GameQuizReviewQueue entry = reviewQueueRepository
                .findByTenantIdAndStudentIdAndQuestionId(tenantId, studentId, questionId)
                .orElseGet(() -> {
                    GameQuizReviewQueue q = new GameQuizReviewQueue();
                    q.setId(UUID.randomUUID());
                    q.setTenantId(tenantId);
                    q.setStudentId(studentId);
                    q.setQuestionId(questionId);
                    q.setWrongCount(0);
                    return q;
                });
        entry.setWrongCount(entry.getWrongCount() + 1);
        entry.setMastered(false);
        entry.setQuizAttemptId(quizAttemptId);
        entry.setLastWrongAt(Instant.now());
        reviewQueueRepository.save(entry);
    }

    private void markMasteredIfInQueue(UUID tenantId, UUID studentId, UUID questionId) {
        reviewQueueRepository.findByTenantIdAndStudentIdAndQuestionId(tenantId, studentId, questionId)
                .ifPresent(entry -> {
                    if (!entry.isMastered()) {
                        entry.setMastered(true);
                        reviewQueueRepository.save(entry);
                    }
                });
    }

    private SubmitQuizSessionResponse buildIdempotentReplayResponse(GameActivityRecord existing) {
        ObjectNode payload = support.readPayload(existing);
        List<UUID> qIds = readUuidList(payload.path("questionIds"));
        Map<UUID, GameContentCatalog> qMap = new HashMap<>();
        catalogRepository.findAllById(qIds).forEach(q -> qMap.put(q.getId(), q));
        List<QuizQuestionItem> items = qIds.stream()
                .map(qMap::get)
                .filter(Objects::nonNull)
                .map(this::toPublicQuestionItem)
                .toList();

        List<QuizQuestionFeedback> feedback = List.of();
        JsonNode fbNode = payload.path("feedback");
        if (fbNode.isArray()) {
            try {
                feedback = objectMapper.convertValue(fbNode, new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        UnlockedEntitlementDto unlocked = null;
        if (existing.getUnlockProofId() != null && existing.getMissionDayId() != null && existing.getSlotId() != null
                && existing.getEntitlementIndex() != null) {
            unlocked = missionDayRepository.findById(existing.getMissionDayId())
                    .flatMap(day -> support.findSlot(support.readSlots(day), existing.getSlotId())
                            .flatMap(slot -> support.findEntitlement(slot, existing.getEntitlementIndex()))
                            .filter(e -> existing.getUnlockProofId().equals(e.getUnlockProofId()))
                            .map(e -> toUnlockedEntitlementDto(day.getId(), existing.getSlotId(), e)))
                    .orElse(null);
        }

        return new SubmitQuizSessionResponse(toSessionDto(existing, items), feedback, unlocked, null);
    }

    private QuizQuestionItem toPublicQuestionItem(GameContentCatalog q) {
        JsonNode spec = quizBankService.readSpec(q);
        String mediaUrl = spec.hasNonNull("mediaUrl") ? spec.get("mediaUrl").asText() : null;
        return new QuizQuestionItem(
                q.getId(),
                spec.path("questionType").asText("ABCD"),
                q.getBody(),
                quizBankService.parseOptions(q),
                quizBankService.parseMatchingPairs(q),
                mediaUrl
        );
    }

    private QuizSessionDto toSessionDto(GameActivityRecord attempt, List<QuizQuestionItem> items) {
        ObjectNode payload = support.readPayload(attempt);
        return new QuizSessionDto(
                attempt.getId(),
                payload.path("purpose").asText("PRACTICE"),
                payload.path("mode").asText("COUNT"),
                payload.path("groupName").asText("TKD_KNOWLEDGE"),
                attempt.getMissionDayId(),
                attempt.getSlotId(),
                attempt.getEntitlementIndex(),
                payload.path("questionVersion").asInt(1),
                items,
                attempt.getStatus(),
                attempt.getScore(),
                payload.path("totalQuestions").asInt(items.size()),
                attempt.getUnlockProofId()
        );
    }

    private UnlockedEntitlementDto toUnlockedEntitlementDto(UUID missionDayId, String slotId, EmbeddedEntitlement e) {
        return new UnlockedEntitlementDto(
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

    private List<UUID> readUuidList(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        try {
            return objectMapper.convertValue(node, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private record GradeResult(boolean correct, String correctOptionId) {}
}
