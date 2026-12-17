package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameAttendanceEntitlement;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.ConfirmAttendanceRequest;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.ConfirmAttendanceResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Game.GameAttendanceEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GameCoachAttendanceService {

    private final ClassSessionRepository classSessionRepo;
    private final UserPersonRepository userPersonRepo;
    private final GamePlayerRepository playerRepo;
    private final GameAttendanceEntitlementRepository attendanceEntitlementRepo;
    private final GameMissionDayRepository missionDayRepo;
    private final GameMissionSupport support;
    private final GameExperimentalFeatureFlagsService flagsService;
    private final GameMissionRewardDelegate rewardDelegate;

    @Transactional
    public ConfirmAttendanceResponse confirmAttendance(
            UUID coachUserId, ConfirmAttendanceRequest request) {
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
                .orElseThrow(() -> new ApiException(GameErrorCode.CLASS_SESSION_NOT_FOUND));

        boolean studentExists = !userPersonRepo.findAllByUser_UserIdAndActiveTrue(request.studentId()).isEmpty()
                || playerRepo.findByStudentId(request.studentId()).isPresent();
        if (!studentExists) {
            throw new ApiException(GameErrorCode.STUDENT_NOT_IN_TENANT);
        }

        LocalDate businessDate = session.getSessionDate() != null
                ? session.getSessionDate()
                : LocalDate.now(GameMissionSupport.VN_ZONE);

        recordAttendanceEntitlementIfAbsent(request.studentId(), request.classSessionId(), businessDate);

        ConfirmAttendanceResponse response = rewardDelegate.grantAttendanceReward(
                request.studentId(), request.classSessionId(), businessDate);

        markDailyAttendanceSlotRewarded(request.studentId(), businessDate);

        return response;
    }

    private void recordAttendanceEntitlementIfAbsent(
            UUID studentId, UUID classSessionId, LocalDate businessDate) {
        if (attendanceEntitlementRepo.findByStudentIdAndOriginalSessionId(
                studentId, classSessionId).isPresent()) {
            return;
        }
        String weekKey = businessDate.get(IsoFields.WEEK_BASED_YEAR)
                + "-W" + String.format("%02d", businessDate.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        GameAttendanceEntitlement record = new GameAttendanceEntitlement();
        record.setId(UUID.randomUUID());
        record.setStudentId(studentId);
        record.setOriginalSessionId(classSessionId);
        record.setWeekKey(weekKey);
        record.setRewardG(flagsService.getAttendanceCoins());
        record.setRewardJ(0);
        record.setStatus("GRANTED");
        try {
            attendanceEntitlementRepo.saveAndFlush(record);
        } catch (DataIntegrityViolationException ignored) {
            // Concurrent confirmation for the same (studentId, classSessionId)
        }
    }

    private void markDailyAttendanceSlotRewarded(UUID studentId, LocalDate businessDate) {
        LocalDate today = LocalDate.now(GameMissionSupport.VN_ZONE);
        missionDayRepo.findByStudentIdAndBusinessDateAndMissionGroup(
                        studentId, today, GameMissionSupport.DAILY_MISSION_GROUP)
                .ifPresent(day -> {
                    List<EmbeddedSlot> slots = support.readSlots(day);
                    support.findSlot(slots, "ATT_1").ifPresent(slot -> {
                        Instant now = Instant.now();
                        if (slot.getFirstCompletedAt() == null) {
                            slot.setFirstCompletedAt(now);
                        }
                        slot.setState("REWARDED");
                        support.findEntitlement(slot, 0).ifPresent(ent -> {
                            if (!"CONSUMED".equals(ent.getStatus())) {
                                ent.setStatus("CONSUMED");
                            }
                        });
                        support.writeSlots(day, slots);
                        missionDayRepo.save(day);
                    });
                });
    }
}
