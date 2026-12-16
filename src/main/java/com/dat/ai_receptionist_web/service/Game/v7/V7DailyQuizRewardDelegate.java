package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.QuizRewardClaimDto;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Seam interface between Quiz Engine (@be-quiz) and Reward Engine (@be-reward)
 * for DAILY knowledge quiz completion rewards & 2/5-3/5-5/5 milestones.
 */
public interface V7DailyQuizRewardDelegate {
    QuizRewardClaimDto grantDailyQuizReward(
            UUID tenantId,
            UUID studentId,
            UUID dailyAssignmentId,
            String slotId,
            LocalDate businessDate,
            String idempotencyKey
    );
}
