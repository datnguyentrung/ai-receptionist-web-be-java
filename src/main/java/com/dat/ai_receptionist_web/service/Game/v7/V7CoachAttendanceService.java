package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameAttendanceEntitlement;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.ConfirmAttendanceRequest;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.ConfirmAttendanceResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Game.GameAttendanceEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.GameProfileRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class V7CoachAttendanceService {

    private final ClassSessionRepository classSessionRepo;
    private final UserPersonRepository userPersonRepo;
    private final GameProfileRepository gameProfileRepo;
    private final GameAttendanceEntitlementRepository attendanceEntitlementRepo;
    private final GameV7DailySlotRepository slotRepo;
    private final GameV7MissionEntitlementRepository missionEntitlementRepo;
    private final V7ExperimentalFeatureFlagsService flagsService;
    private final V7MissionRewardDelegate rewardDelegate;

    @Transactional
    public ConfirmAttendanceResponse confirmAttendance(
            UUID tenantId, UUID coachUserId, ConfirmAttendanceRequest request) {
        if (!flagsService.isAcceptanceEnabled()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Attendance reward policy pending approval.");
        }
        if (request.studentId() == null || request.classSessionId() == null) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "studentId and classSessionId are required.");
        }
        if (coachUserId.equals(request.studentId())) {
            throw new ApiException(GameErrorCode.SELF_ATTENDANCE_FORBIDDEN);
        }

        ClassSession session = classSessionRepo.findById(request.classSessionId())
                .filter(s -> tenantId.equals(s.getTenantId()))
                .orElseThrow(() -> new ApiException(GameErrorCode.CLASS_SESSION_NOT_FOUND));

        boolean studentInTenant = !userPersonRepo.findAllByTenantIdAndUser_UserIdAndActiveTrue(
                tenantId, request.studentId()).isEmpty()
                || gameProfileRepo.findByTenantIdAndStudentId(tenantId, request.studentId()).isPresent();
        if (!studentInTenant) {
            throw new ApiException(GameErrorCode.STUDENT_NOT_IN_TENANT);
        }

        LocalDate businessDate = session.getSessionDate() != null
                ? session.getSessionDate()
                : LocalDate.now(V7MissionSupport.VN_ZONE);

        recordAttendanceEntitlementIfAbsent(tenantId, request.studentId(), request.classSessionId(), businessDate);

        ConfirmAttendanceResponse response = rewardDelegate.grantAttendanceReward(
                tenantId, request.studentId(), request.classSessionId(), businessDate);

        markDailyAttendanceSlotRewarded(tenantId, request.studentId(), businessDate);

        return response;
    }

    private void recordAttendanceEntitlementIfAbsent(
            UUID tenantId, UUID studentId, UUID classSessionId, LocalDate businessDate) {
        if (attendanceEntitlementRepo.findByTenantIdAndStudentIdAndOriginalSessionId(
                tenantId, studentId, classSessionId).isPresent()) {
            return;
        }
        String weekKey = businessDate.get(IsoFields.WEEK_BASED_YEAR)
                + "-W" + String.format("%02d", businessDate.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        GameAttendanceEntitlement record = new GameAttendanceEntitlement();
        record.setId(UUID.randomUUID());
        record.setTenantId(tenantId);
        record.setStudentId(studentId);
        record.setOriginalSessionId(classSessionId);
        record.setWeekKey(weekKey);
        record.setRewardG(flagsService.getAttendanceCoins());
        record.setRewardJ(0);
        record.setStatus("GRANTED");
        try {
            attendanceEntitlementRepo.saveAndFlush(record);
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent confirmation for the same (tenantId, studentId, classSessionId)
        }
    }

    private void markDailyAttendanceSlotRewarded(UUID tenantId, UUID studentId, LocalDate businessDate) {
        LocalDate today = LocalDate.now(V7MissionSupport.VN_ZONE);
        slotRepo.findByTenantIdAndStudentIdAndBusinessDateAndSlotId(tenantId, studentId, today, "ATT_1")
                .ifPresent(slot -> {
                    Instant now = Instant.now();
                    if (slot.getFirstCompletedAt() == null) {
                        slot.setFirstCompletedAt(now);
                    }
                    slot.setState("REWARDED");
                    slot.setUpdatedAt(now);
                    slotRepo.save(slot);

                    missionEntitlementRepo.findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
                                    slot.getDailyAssignmentId(), slot.getSlotId(), 0)
                            .ifPresent(ent -> {
                                if (!"CONSUMED".equals(ent.getStatus())) {
                                    ent.setStatus("CONSUMED");
                                    ent.setUpdatedAt(now);
                                    missionEntitlementRepo.save(ent);
                                }
                            });
                });
    }
}
