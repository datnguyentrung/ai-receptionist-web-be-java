package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.error.AttemptLeaseConflictException;
import com.dat.ai_receptionist_web.service.Game.v7.V7CoachAttendanceService;
import com.dat.ai_receptionist_web.service.Game.v7.V7MissionAssignmentService;
import com.dat.ai_receptionist_web.service.Game.v7.V7MissionAttemptService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/v7/missions")
@RequiredArgsConstructor
public class V7MissionController {

    private final V7MissionAssignmentService assignmentService;
    private final V7MissionAttemptService attemptService;
    private final V7CoachAttendanceService attendanceService;

    private UUID currentUserId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    private UUID currentTenantId() {
        return TenantContext.requireTenantId();
    }

    @ExceptionHandler(AttemptLeaseConflictException.class)
    public ResponseEntity<AttemptLeaseConflictError> handleLeaseConflict(AttemptLeaseConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new AttemptLeaseConflictError(
                "ATTEMPT_LEASE_CONFLICT",
                HttpStatus.CONFLICT.value(),
                ex.getActiveAttemptId(),
                ex.getActiveDeviceId(),
                ex.getLeaseExpiresAt()
        ));
    }

    @GetMapping("/daily")
    public GetDailyMissionsResponse getDailyMissions() {
        return assignmentService.getDailyMissions(currentTenantId(), currentUserId());
    }

    @PostMapping("/daily/swap")
    public SwapDailySlotResponse swapDailySlot(@RequestBody SwapDailySlotRequest request) {
        return assignmentService.swapDailySlot(currentTenantId(), currentUserId(), request);
    }

    @GetMapping("/attempts/active")
    public GetActiveAttemptResponse getActiveAttempt() {
        return attemptService.getActiveAttempt(currentTenantId(), currentUserId());
    }

    @PostMapping("/attempts/start")
    public StartMissionAttemptResponse startAttempt(@RequestBody StartMissionAttemptRequest request) {
        return attemptService.startAttempt(currentTenantId(), currentUserId(), request);
    }

    @PostMapping("/attempts/{attemptId}/heartbeat")
    public HeartbeatMissionAttemptResponse heartbeat(
            @PathVariable UUID attemptId,
            @RequestBody HeartbeatMissionAttemptRequest request
    ) {
        return attemptService.heartbeat(currentTenantId(), currentUserId(), attemptId, request);
    }

    @PostMapping("/attempts/{attemptId}/finish")
    public FinishMissionAttemptResponse finish(
            @PathVariable UUID attemptId,
            @RequestBody FinishMissionAttemptRequest request
    ) {
        return attemptService.finish(currentTenantId(), currentUserId(), attemptId, request);
    }

    @PostMapping("/attempts/{attemptId}/retry")
    public RetryMissionAttemptResponse retry(
            @PathVariable UUID attemptId,
            @RequestBody RetryMissionAttemptRequest request
    ) {
        return attemptService.retry(currentTenantId(), currentUserId(), attemptId, request);
    }

    @PostMapping("/attempts/{attemptId}/cancel")
    public CancelMissionAttemptResponse cancel(
            @PathVariable UUID attemptId,
            @RequestBody CancelMissionAttemptRequest request
    ) {
        return attemptService.cancel(currentTenantId(), currentUserId(), attemptId, request);
    }

    @PostMapping("/attempts/{attemptId}/expire")
    public ExpireMissionAttemptResponse expire(
            @PathVariable UUID attemptId,
            @RequestBody(required = false) ExpireMissionAttemptRequest request
    ) {
        return attemptService.expire(currentTenantId(), currentUserId(), attemptId, request);
    }

    @PostMapping("/attendance/confirm")
    @PreAuthorize("hasAnyRole('COACH','ADMIN','HEAD_COACH') or hasAnyAuthority('SESSION_ATTENDANCE_CREATE','SESSION_ATTENDANCE_UPDATE','ROLE_COACH','COACH')")
    public ConfirmAttendanceResponse confirmAttendance(@RequestBody ConfirmAttendanceRequest request) {
        return attendanceService.confirmAttendance(currentTenantId(), currentUserId(), request);
    }
}
