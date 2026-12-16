package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.ConfirmAttendanceResponse;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.FinishMissionAttemptRequest;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.FinishMissionAttemptResponse;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Seam interface between Mission/Attempt/Attendance (@be-mission) and Reward Engine (@be-reward).
 */
public interface GameMissionRewardDelegate {
    FinishMissionAttemptResponse verifyAndRewardAttempt(
            UUID tenantId,
            UUID studentId,
            UUID attemptId,
            FinishMissionAttemptRequest request
    );

    ConfirmAttendanceResponse grantAttendanceReward(
            UUID tenantId,
            UUID studentId,
            UUID classSessionId,
            LocalDate businessDate
    );
}
