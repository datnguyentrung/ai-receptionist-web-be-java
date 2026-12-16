package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameQuizAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizQuestion;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameQuizAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizQuestionRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizReviewQueueRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
public class V7QuizEngineService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> VALID_PURPOSES = Set.of("DAILY", "PRACTICE", "UNLOCK");
    private static final Set<String> VALID_MODES = Set.of("COUNT", "TIME", "SURVIVAL", "COMBO");
    private static final int UNLOCK_QUESTION_COUNT = 3;
    private static final int DEFAULT_QUIZ_QUESTION_COUNT = 3;

    private final V7QuizBankService quizBankService;
    private final GameQuizAttemptRepository quizAttemptRepository;
    private final GameV7QuizQuestionRepository questionRepository;
    private final GameV7QuizReviewQueueRepository reviewQueueRepository;
    private final GameV7DailySlotRepository dailySlotRepository;
    private final GameV7MissionEntitlementRepository entitlementRepository;
    private final ObjectProvider<V7DailyQuizRewardDelegate> dailyQuizRewardDelegateProvider;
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
            GameV7DailySlot slot = dailySlotRepository.findByDailyAssignmentIdAndSlotId(req.dailyAssignmentId(), req.targetSlotId())
                    .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Daily slot not found"));
            if (!tenantId.equals(slot.getTenantId()) || !studentId.equals(slot.getStudentId())) {
                throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Slot ownership mismatch");
            }
            if (!"STD_KNOWLEDGE".equals(slot.getSlotType()) || !req.group().equals(slot.getMissionGroup()) || !slot.isEligible()) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Target slot is not STD_KNOWLEDGE");
            }
        }

        List<GameV7QuizQuestion> pool = new ArrayList<>(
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
        List<GameV7QuizQuestion> selected = pool.subList(0, count);

        List<UUID> selectedIds = selected.stream().map(GameV7QuizQuestion::getId).toList();
        GameQuizAttempt attempt = new GameQuizAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(tenantId);
        attempt.setStudentId(studentId);
        attempt.setAssignmentId(req.dailyAssignmentId());
        attempt.setPurpose(req.purpose());
        attempt.setMode(req.mode());
        attempt.setGroupName(req.group());
        attempt.setTargetSlotId(req.targetSlotId());
        attempt.setTargetEntitlementIndex(req.targetEntitlementIndex());
        attempt.setQuestionVersion(1);
        attempt.setStatus("IN_PROGRESS");
        attempt.setScore(0);
        attempt.setTotalQuestions(selected.size());
        attempt.setStartedAt(Instant.now());
        attempt.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));
        try {
            attempt.setQuestionIdsJson(objectMapper.writeValueAsString(selectedIds));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize quiz question IDs", e);
        }

        quizAttemptRepository.save(attempt);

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
            Optional<GameQuizAttempt> existingByKey = quizAttemptRepository
                    .findByTenantIdAndStudentIdAndIdempotencyKey(tenantId, studentId, req.idempotencyKey());
            if (existingByKey.isPresent()) {
                return buildIdempotentReplayResponse(existingByKey.get());
            }
        }

        GameQuizAttempt attempt = quizAttemptRepository.findByIdAndTenantIdAndStudentId(quizSessionId, tenantId, studentId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Quiz session not found: " + quizSessionId));

        if (!"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Quiz session already finalized with status " + attempt.getStatus());
        }

        List<UUID> questionIds = readUuidList(attempt.getQuestionIdsJson());
        Map<UUID, GameV7QuizQuestion> questionMap = new HashMap<>();
        questionRepository.findAllById(questionIds).forEach(q -> questionMap.put(q.getId(), q));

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
            GameV7QuizQuestion q = questionMap.get(qId);
            if (!quizBankService.canPlay(tenantId, attempt.getGroupName(), q)) {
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
            feedbackList.add(new QuizQuestionFeedback(
                    qId,
                    graded.correct(),
                    graded.correctOptionId(),
                    q.getExplanation() != null ? q.getExplanation() : ""
            ));
        }

        int total = questionIds.size();
        boolean passed = switch (attempt.getPurpose()) {
            case "UNLOCK" -> score == UNLOCK_QUESTION_COUNT && total == UNLOCK_QUESTION_COUNT;
            case "DAILY" -> total > 0 && score >= Math.max(1, (int) Math.ceil(total * 2.0 / 3.0));
            default -> total > 0 && score == total; // PRACTICE
        };

        attempt.setScore(score);
        attempt.setCorrectCount(score);
        attempt.setPassed(passed);
        attempt.setStatus(passed ? "PASSED" : "FAILED");
        attempt.setSubmittedAt(Instant.now());
        attempt.setIdempotencyKey(req.idempotencyKey());
        attempt.setRevision(attempt.getRevision() + 1);
        try {
            attempt.setAnswersJson(objectMapper.writeValueAsString(req.answers() != null ? req.answers() : List.of()));
            attempt.setFeedbackJson(objectMapper.writeValueAsString(feedbackList));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize quiz feedback", e);
        }

        UnlockedEntitlementDto unlockedEntitlement = null;
        QuizRewardClaimDto rewardClaim = null;

        if ("UNLOCK".equals(attempt.getPurpose()) && passed) {
            GameV7MissionEntitlement unlocked = applyAtomicUnlock(tenantId, studentId, attempt);
            unlockedEntitlement = toUnlockedEntitlementDto(unlocked);
        } else if ("DAILY".equals(attempt.getPurpose()) && passed) {
            V7DailyQuizRewardDelegate rewardDelegate = dailyQuizRewardDelegateProvider.getIfAvailable();
            if (rewardDelegate != null) {
                LocalDate businessDate = dailySlotRepository
                        .findByDailyAssignmentIdAndSlotId(attempt.getAssignmentId(), attempt.getTargetSlotId())
                        .map(GameV7DailySlot::getBusinessDate)
                        .orElseGet(() -> LocalDate.now(VN_ZONE));
                String idemKey = req.idempotencyKey() != null && !req.idempotencyKey().isBlank()
                        ? req.idempotencyKey()
                        : "QUIZ_" + attempt.getId();
                rewardClaim = rewardDelegate.grantDailyQuizReward(
                        tenantId, studentId, attempt.getAssignmentId(), attempt.getTargetSlotId(), businessDate, idemKey);
            }
        }
        // PRACTICE grants 0 coins, 0 EXP, 0 stats by design.

        quizAttemptRepository.save(attempt);
        return new SubmitQuizSessionResponse(
                toSessionDto(attempt, questionItems),
                feedbackList,
                unlockedEntitlement,
                rewardClaim
        );
    }

    private GameV7MissionEntitlement validateUnlockGate(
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

        GameV7DailySlot slot = dailySlotRepository.findByDailyAssignmentIdAndSlotId(dailyAssignmentId, targetSlotId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Target slot not found"));
        if (!tenantId.equals(slot.getTenantId()) || !studentId.equals(slot.getStudentId())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Slot ownership mismatch");
        }
        if (!"STD_PHYSICAL".equals(slot.getSlotType())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "Quiz unlock is only supported for STD_PHYSICAL slots");
        }

        List<GameV7MissionEntitlement> entitlements = entitlementRepository
                .findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(dailyAssignmentId, targetSlotId);
        Map<Integer, GameV7MissionEntitlement> byIndex = new HashMap<>();
        for (GameV7MissionEntitlement e : entitlements) {
            byIndex.put(e.getEntitlementIndex(), e);
        }

        // Sequential gate: 0..2 must be CONSUMED before 3; 0..3 must be CONSUMED before 4
        for (int i = 0; i < targetEntitlementIndex; i++) {
            GameV7MissionEntitlement prior = byIndex.get(i);
            if (prior == null || !"CONSUMED".equals(prior.getStatus())) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                        "Sequential unlock gate blocked: entitlement " + i + " must be CONSUMED before unlocking " + targetEntitlementIndex);
            }
        }

        GameV7MissionEntitlement target = byIndex.get(targetEntitlementIndex);
        if (target == null || !"LOCKED".equals(target.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Target entitlement " + targetEntitlementIndex + " is not LOCKED");
        }
        return target;
    }

    private GameV7MissionEntitlement applyAtomicUnlock(UUID tenantId, UUID studentId, GameQuizAttempt attempt) {
        GameV7MissionEntitlement target = validateUnlockGate(
                tenantId, studentId, attempt.getAssignmentId(), attempt.getTargetSlotId(), attempt.getTargetEntitlementIndex());
        UUID proofId = UUID.randomUUID();
        attempt.setUnlockProofId(proofId);

        target.setStatus("AVAILABLE");
        target.setUnlockProofId(proofId);
        target.setUpdatedAt(Instant.now());
        return entitlementRepository.save(target);
    }

    private GradeResult gradeQuestion(GameV7QuizQuestion q, QuizAnswerSubmission sub) {
        if (sub == null) {
            return new GradeResult(false, extractCorrectOptionId(q));
        }
        try {
            JsonNode correctNode = objectMapper.readTree(q.getCorrectAnswerJson());
            if ("MATCHING".equals(q.getQuestionType())) {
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

    private String extractCorrectOptionId(GameV7QuizQuestion q) {
        if ("MATCHING".equals(q.getQuestionType())) return null;
        try {
            return objectMapper.readTree(q.getCorrectAnswerJson()).path("optionId").asText(null);
        } catch (Exception e) {
            return null;
        }
    }

    private void enqueueWrongAnswer(UUID tenantId, UUID studentId, UUID questionId, UUID quizAttemptId) {
        GameV7QuizReviewQueue entry = reviewQueueRepository
                .findByTenantIdAndStudentIdAndQuestionId(tenantId, studentId, questionId)
                .orElseGet(() -> {
                    GameV7QuizReviewQueue q = new GameV7QuizReviewQueue();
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

    private SubmitQuizSessionResponse buildIdempotentReplayResponse(GameQuizAttempt existing) {
        List<UUID> qIds = readUuidList(existing.getQuestionIdsJson());
        Map<UUID, GameV7QuizQuestion> qMap = new HashMap<>();
        questionRepository.findAllById(qIds).forEach(q -> qMap.put(q.getId(), q));
        List<QuizQuestionItem> items = qIds.stream()
                .map(qMap::get)
                .filter(Objects::nonNull)
                .map(this::toPublicQuestionItem)
                .toList();

        List<QuizQuestionFeedback> feedback = List.of();
        if (existing.getFeedbackJson() != null && !existing.getFeedbackJson().isBlank()) {
            try {
                feedback = objectMapper.readValue(existing.getFeedbackJson(), new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        UnlockedEntitlementDto unlocked = null;
        if (existing.getUnlockProofId() != null) {
            unlocked = entitlementRepository.findByUnlockProofId(existing.getUnlockProofId())
                    .map(this::toUnlockedEntitlementDto)
                    .orElse(null);
        }

        return new SubmitQuizSessionResponse(toSessionDto(existing, items), feedback, unlocked, null);
    }

    private QuizQuestionItem toPublicQuestionItem(GameV7QuizQuestion q) {
        return new QuizQuestionItem(
                q.getId(),
                q.getQuestionType(),
                q.getPrompt(),
                quizBankService.parseOptions(q),
                quizBankService.parseMatchingPairs(q),
                q.getMediaUrl()
        );
    }

    private QuizSessionDto toSessionDto(GameQuizAttempt attempt, List<QuizQuestionItem> items) {
        return new QuizSessionDto(
                attempt.getId(),
                attempt.getPurpose(),
                attempt.getMode(),
                attempt.getGroupName(),
                attempt.getAssignmentId(),
                attempt.getTargetSlotId(),
                attempt.getTargetEntitlementIndex(),
                attempt.getQuestionVersion(),
                items,
                attempt.getStatus(),
                attempt.getScore(),
                attempt.getTotalQuestions(),
                attempt.getUnlockProofId()
        );
    }

    private UnlockedEntitlementDto toUnlockedEntitlementDto(GameV7MissionEntitlement e) {
        return new UnlockedEntitlementDto(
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

    private List<UUID> readUuidList(String json) {
        try {
            if (json == null || json.isBlank()) return List.of();
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private record GradeResult(boolean correct, String correctOptionId) {}
}
