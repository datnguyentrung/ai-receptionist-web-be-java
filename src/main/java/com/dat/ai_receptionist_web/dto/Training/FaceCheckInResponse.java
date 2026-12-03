package com.dat.ai_receptionist_web.dto.Training;

import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record FaceCheckInResponse(
        Status status,
        Action action,
        PersonSummary person,
        SessionSummary session,
        UUID recordId,
        LocalDateTime checkInTime,
        LocalTime checkOutTime,
        UUID requestId,
        float confidence,
        AttendanceStatus attendanceStatus,
        String message,
        ErrorSummary error,
        Decision decision,
        List<AttendanceContextItem> contexts
) {
    public FaceCheckInResponse(Status status, Action action, PersonSummary person, SessionSummary session,
                               UUID recordId, LocalDateTime checkInTime, LocalTime checkOutTime, UUID requestId,
                               float confidence, AttendanceStatus attendanceStatus, String message, ErrorSummary error) {
        this(status, action, person, session, recordId, checkInTime, checkOutTime, requestId, confidence,
                attendanceStatus, message, error,
                status == Status.SUCCESS ? Decision.AUTO_CHECKED_IN : Decision.REJECTED, List.of());
    }
    public enum Status {
        SUCCESS,
        REJECTED
    }

    public enum Decision {
        AUTO_CHECKED_IN,
        REVIEW_CONTEXT,
        REJECTED
    }

    public enum Action {
        STUDENT_CHECK_IN,
        STAFF_TIMESHEET_CHECKED_IN,
        STAFF_TIMESHEET_CHECKED_OUT,
        COACH_CHECKED_IN,
        COACH_CHECKED_OUT
    }

    public record PersonSummary(
            UUID personId,
            String fullName,
            String personCode,
            String faceImagePath
    ) {
    }

    public record SessionSummary(
            UUID classSessionId,
            String courseName,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime
    ) {
    }

    public record ErrorSummary(
            String code,
            String title,
            String detail
    ) {
    }

    /** A flat projection of planned schedule plus its actual generated session. */
    public record AttendanceContextItem(
            String contextType,
            UUID participationId,
            UUID classSessionId,
            String courseName,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            boolean sessionGenerated,
            boolean attendanceClosed,
            boolean faceAutoEligible,
            boolean manualCheckInAllowed,
            boolean checkOutAllowed,
            boolean earlyLeaveAllowed,
            UUID existingRecordId,
            LocalDateTime checkInTime,
            LocalTime checkOutTime,
            String state,
            String disabledReason,
            String message
    ) {}
}
