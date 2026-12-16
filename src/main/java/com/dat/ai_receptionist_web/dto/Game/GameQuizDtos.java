package com.dat.ai_receptionist_web.dto.Game;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GameQuizDtos {
    private GameQuizDtos() {}

    // =========================================================================
    // Quiz Session Start / Submit (aligned with v7-mission.contracts.ts 5.2.0)
    // =========================================================================

    public record StartQuizSessionRequest(
            String purpose,                // DAILY | PRACTICE | UNLOCK
            String mode,                   // COUNT | TIME | SURVIVAL | COMBO
            String group,                  // TKD_KNOWLEDGE | CENTER_KNOWLEDGE
            UUID dailyAssignmentId,
            String targetSlotId,
            Integer targetEntitlementIndex, // 3 | 4 when purpose == UNLOCK
            String difficulty              // optional filter: EASY | MEDIUM | HARD
    ) {}

    public record QuizOptionItem(
            String id,
            String label
    ) {}

    public record QuizMatchingPairItem(
            String leftId,
            String leftLabel,
            String rightId,
            String rightLabel
    ) {}

    /**
     * Question item returned on session start.
     * NEVER includes correct answers or explanations.
     */
    public record QuizQuestionItem(
            UUID questionId,
            String questionType,           // ABCD | TRUE_FALSE | MATCHING
            String prompt,
            List<QuizOptionItem> options,
            List<QuizMatchingPairItem> matchingPairs,
            String mediaUrl
    ) {}

    public record QuizSessionDto(
            UUID quizSessionId,
            String purpose,
            String mode,
            String group,
            UUID dailyAssignmentId,
            String targetSlotId,
            Integer targetEntitlementIndex,
            int questionVersion,
            List<QuizQuestionItem> questions,
            String status,                 // IN_PROGRESS | PASSED | FAILED | EXPIRED
            int score,
            int totalQuestions,
            UUID unlockProofId
    ) {}

    public record StartQuizSessionResponse(
            QuizSessionDto session
    ) {}

    public record MatchingSelection(
            String leftId,
            String rightId
    ) {}

    public record QuizAnswerSubmission(
            UUID questionId,
            String selectedOptionId,
            List<MatchingSelection> matchingSelections
    ) {}

    public record SubmitQuizSessionRequest(
            List<QuizAnswerSubmission> answers,
            long clientElapsedMs,
            String idempotencyKey
    ) {}

    public record QuizQuestionFeedback(
            UUID questionId,
            boolean correct,
            String correctOptionId,
            String explanation
    ) {}

    public record UnlockedEntitlementDto(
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

    public record QuizRewardClaimDto(
            UUID claimId,
            String businessKey,
            String source,
            int coinsDelta,
            int expDelta,
            Map<String, Integer> statDeltas,
            int formDelta,
            Instant createdAt
    ) {}

    public record SubmitQuizSessionResponse(
            QuizSessionDto session,
            List<QuizQuestionFeedback> feedback,
            UnlockedEntitlementDto unlockedEntitlement,
            QuizRewardClaimDto rewardClaim
    ) {}

    // =========================================================================
    // Knowledge Bank & Admin / Pilot Management
    // =========================================================================

    public record CreateQuizQuestionRequest(
            String groupName,              // TKD_KNOWLEDGE | CENTER_KNOWLEDGE
            String questionType,           // ABCD | TRUE_FALSE | MATCHING
            String difficulty,             // EASY | MEDIUM | HARD
            String category,
            String prompt,
            List<QuizOptionItem> options,
            List<QuizMatchingPairItem> matchingPairs,
            String correctOptionId,        // for ABCD / TRUE_FALSE
            List<MatchingSelection> correctPairs, // for MATCHING
            String explanation,
            String mediaUrl
    ) {}

    public record ApproveQuizQuestionRequest(
            boolean approved               // true -> APPROVED, false -> REJECTED
    ) {}

    public record QuizQuestionAdminDto(
            UUID questionId,
            UUID tenantId,
            String groupName,
            String questionType,
            String difficulty,
            String category,
            int questionVersion,
            String prompt,
            String approvalStatus,
            UUID approvedByUserId,
            Instant approvedAt,
            Instant createdAt
    ) {}

    public record StudentReviewQueueItemDto(
            UUID reviewId,
            UUID questionId,
            String groupName,
            String questionType,
            String difficulty,
            String prompt,
            String explanation,
            int wrongCount,
            boolean mastered,
            Instant lastWrongAt
    ) {}

    public record V6QuestionsAuditDto(
            int totalQuestions,
            int pendingReviewCount,
            int approvedCount,
            int autoApprovedCount,
            Map<String, Integer> byCategory
    ) {}
}
