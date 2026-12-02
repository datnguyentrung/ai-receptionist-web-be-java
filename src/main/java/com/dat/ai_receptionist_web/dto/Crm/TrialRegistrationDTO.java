package com.dat.ai_receptionist_web.dto.Crm;

import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class TrialRegistrationDTO {
    private TrialRegistrationDTO() {
    }

    public record ListFilter(
            LocalDate fromDate,
            LocalDate toDate,
            String search,
            TrialRegistrationStatus status,
            UUID leadId,
            UUID courseId,
            List<Long> branchIds,
            List<SessionType> shifts,
            List<Weekday> weekdays,
            List<ScheduleLevel> scheduleLevels,
            List<BranchLocation> locations
    ) {
    }

    public record CreateRequest(
            @NotNull UUID leadId,
            UUID classSessionId,
            UUID coachPersonId,
            @NotNull TrialRegistrationStatus status,
            LocalDateTime checkedInAt,
            @Size(max = 1000) String coachFeedback,
            @Size(max = 1000) String outcomeNote
    ) {
    }

    public record UpdateRequest(
            UUID classSessionId,
            UUID coachPersonId,
            @NotNull TrialRegistrationStatus status,
            LocalDateTime checkedInAt,
            @Size(max = 1000) String coachFeedback,
            @Size(max = 1000) String outcomeNote
    ) {
    }

    public record SimpleResponse(
            UUID trialRegistrationId,
            UUID leadId,
            String leadFullName,
            String leadPhoneNumber,
            TrialRegistrationStatus status,
            UUID classSessionId,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            UUID courseId,
            String courseName,
            Long branchId,
            String branchName,
            SessionType shift,
            Weekday weekday,
            ScheduleLevel scheduleLevel,
            BranchLocation location,
            UUID coachPersonId,
            String coachPersonName,
            LocalDateTime checkedInAt
    ) {
    }

    public record Response(
            UUID trialRegistrationId,
            UUID leadId,
            String leadFullName,
            String leadPhoneNumber,
            TrialRegistrationStatus status,
            UUID classSessionId,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            UUID courseId,
            String courseName,
            Long branchId,
            String branchName,
            SessionType shift,
            Weekday weekday,
            ScheduleLevel scheduleLevel,
            BranchLocation location,
            UUID coachPersonId,
            String coachPersonName,
            LocalDateTime checkedInAt,
            String coachFeedback,
            String outcomeNote,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}
