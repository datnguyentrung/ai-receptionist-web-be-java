package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.ConfirmAttendanceResponse;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.FinishMissionAttemptRequest;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.FinishMissionAttemptResponse;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Seam interface between Mission/Attempt/Attendance (@be-mission) and Reward Engine (@be-reward).
 */
public interface V7MissionRewardDelegate {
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
