package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.dto.Training.CheckInCandidate;
import com.dat.ai_receptionist_web.dto.Training.FaceCheckInResponse;
import com.dat.ai_receptionist_web.repository.Training.AttendanceContextRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Reads all planned and actual attendance state for one person in one bounded projection query.
 */
@Service
@RequiredArgsConstructor
public class AttendanceContextQueryService {
    private final AttendanceContextRepository repository;

    @Transactional(readOnly = true)
    public List<Context> find(
            UUID personId,
            LocalDateTime now) {
        return repository.findDailyContexts(
                        personId,
                        now.toLocalDate(),
                        now.getDayOfWeek().name()
                ).stream()
                .map(row -> Context.from(
                        row,
                        now
                )).toList();
    }

    public record Context(
            AttendanceContextRepository.AttendanceContextRow row,
            boolean inWindow,
            boolean checkedIn,
            boolean open
    ) {
        static Context from(
                AttendanceContextRepository.AttendanceContextRow row,
                LocalDateTime now) {
            var start = LocalDateTime.of(
                    row.getSessionDate(),
                    row.getStartTime()
            ).minusMinutes(30);
            var end = LocalDateTime.of(
                    row.getSessionDate(),
                    row.getEndTime()
            );
            boolean checkedIn = row.getAttendanceCheckInTime() != null || row.getTimesheetCheckInTime() != null;
            boolean open =
                    "STAFF".equals(row.getContextType()) && checkedIn && row.getCheckOutTime() == null && !now.isAfter(end);
            return new Context(
                    row,
                    !now.isBefore(start) && !now.isAfter(end),
                    checkedIn,
                    open
            );
        }

        public boolean generated() {
            return row.getClassSessionId() != null;
        }

        public boolean usableSession() {
            return generated() && "ACTIVE".equals(row.getSessionStatus());
        }

        public boolean eligibleForFace() {
            return usableSession() && inWindow && !row.getAttendanceClosed() && !checkedIn;
        }

        public boolean manualCheckInAllowed() {
            return usableSession() && inWindow && !checkedIn;
        }

        public boolean earlyLeaveAllowed() {
            return open;
        }

        public CheckInCandidate candidate() {
            return new CheckInCandidate(
                    CheckInCandidate.ContextType.valueOf(row.getContextType()),
                    row.getClassSessionId(),
                    row.getParticipationId(),
                    null,
                    row.getSessionDate(),
                    row.getStartTime(),
                    row.getEndTime()
            );
        }

        public FaceCheckInResponse.AttendanceContextItem response() {
            String state = !generated() ? "SESSION_NOT_GENERATED" : !usableSession() ? "SESSION_UNAVAILABLE" : row.getAttendanceClosed() ? "ATTENDANCE_CLOSED" :
                                                                    open ? "OPEN" : checkedIn ? "CHECKED_IN" :
                                                                                    inWindow ? "AVAILABLE" :
                                                                                    "BEFORE_WINDOW";
            return new FaceCheckInResponse.AttendanceContextItem(
                    row.getContextType(),
                    row.getParticipationId(),
                    row.getClassSessionId(),
                    row.getCourseName(),
                    row.getSessionDate(),
                    row.getStartTime(),
                    row.getEndTime(),
                    generated(),
                    row.getAttendanceClosed(),
                    eligibleForFace(),
                    manualCheckInAllowed(),
                    open,
                    earlyLeaveAllowed(),
                    row.getRecordId(),
                    row.getAttendanceCheckInTime(),
                    row.getCheckOutTime(),
                    state,
                    manualCheckInAllowed() || open ? null : state,
                    state
            );
        }
    }
}
