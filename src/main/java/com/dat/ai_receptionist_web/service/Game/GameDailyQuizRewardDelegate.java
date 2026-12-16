package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.QuizRewardClaimDto;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Seam interface between Quiz Engine (@be-quiz) and Reward Engine (@be-reward)
 * for DAILY knowledge quiz completion rewards & 2/5-3/5-5/5 milestones.
 */
public interface GameDailyQuizRewardDelegate {
    QuizRewardClaimDto grantDailyQuizReward(
            UUID tenantId,
            UUID studentId,
            UUID dailyAssignmentId,
            String slotId,
            LocalDate businessDate,
            String idempotencyKey
    );
}
