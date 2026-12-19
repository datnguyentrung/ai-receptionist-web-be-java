package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

public final class CourseScheduleDTO {
    private CourseScheduleDTO() {
    }

    public record CreateRequest(
            @NotNull
            UUID courseId,
            @NotNull
            Long branchId,
            @NotNull
            Weekday weekday,
            @NotNull
            LocalTime startTime,
            @NotNull
            LocalTime endTime,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull
            SessionType sessionType
    ) {
    }

    public record UpdateRequest(
            @NotNull
            Long branchId,
            @NotNull
            Weekday weekday,
            @NotNull
            LocalTime startTime,
            @NotNull
            LocalTime endTime,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull
            SessionType sessionType,
            LocalDate effectiveFrom
    ) {
        public UpdateRequest(
                Long branchId,
                Weekday weekday,
                LocalTime startTime,
                LocalTime endTime,
                LocalDate startDate,
                LocalDate endDate,
                ScheduleStatus status,
                com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType
        ) {
            this(
                    branchId,
                    weekday,
                    startTime,
                    endTime,
                    startDate,
                    endDate,
                    status,
                    sessionType,
                    null
            );
        }
    }

    public record TypeChangePolicy(
            boolean requiresEffectiveDate,
            long enrollmentCount,
            long bookingCount,
            LocalDate suggestedEffectiveFrom
    ) {
    }

    public record UpsertRequest(
            @NotNull
            Long branchId,
            @NotNull
            Weekday weekday,
            @NotNull
            LocalTime startTime,
            @NotNull
            LocalTime endTime,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull
            com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType
    ) {
    }

    public record Response(
            UUID courseScheduleId,
            UUID courseId,
            BranchDTO.Response branch,
            Weekday weekday,
            LocalTime startTime,
            LocalTime endTime,
            java.util.List<CourseStaffAssignmentDTO.BriefResponse> staffAssignments,
            LocalDate startDate,
            LocalDate endDate,
            ScheduleStatus status,
            com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            UUID successorScheduleId
    ) {
        public Response(
                UUID courseScheduleId,
                UUID courseId,
                BranchDTO.Response branch,
                Weekday weekday,
                LocalTime startTime,
                LocalTime endTime,
                java.util.List<CourseStaffAssignmentDTO.BriefResponse> staffAssignments,
                LocalDate startDate,
                LocalDate endDate,
                ScheduleStatus status,
                com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
                LocalDateTime createdAt,
                LocalDateTime updatedAt
        ) {
            this(
                    courseScheduleId,
                    courseId,
                    branch,
                    weekday,
                    startTime,
                    endTime,
                    staffAssignments,
                    startDate,
                    endDate,
                    status,
                    sessionType,
                    createdAt,
                    updatedAt,
                    null
            );
        }
    }

    public record SimpleResponse(
            UUID courseScheduleId,
            CourseDTO.BriefResponse course,
            BranchDTO.SimpleResponse branch,
            Weekday weekday,
            LocalTime startTime,
            LocalTime endTime,
            LocalDate startDate,
            LocalDate endDate,
            ScheduleStatus status,
            com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
            ClassSessionDTO.LearningProgress learningProgress,
            UUID successorScheduleId
    ) {
        public SimpleResponse(
                UUID courseScheduleId,
                CourseDTO.BriefResponse course,
                BranchDTO.SimpleResponse branch,
                Weekday weekday,
                LocalTime startTime,
                LocalTime endTime,
                LocalDate startDate,
                LocalDate endDate,
                ScheduleStatus status,
                com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
                ClassSessionDTO.LearningProgress learningProgress
        ) {
            this(
                    courseScheduleId,
                    course,
                    branch,
                    weekday,
                    startTime,
                    endTime,
                    startDate,
                    endDate,
                    status,
                    sessionType,
                    learningProgress,
                    null
            );
        }

        public SimpleResponse(
                UUID courseScheduleId,
                CourseDTO.BriefResponse course,
                BranchDTO.SimpleResponse branch,
                Weekday weekday,
                LocalTime startTime,
                LocalTime endTime,
                LocalDate startDate,
                LocalDate endDate,
                ScheduleStatus status
        ) {
            this(
                    courseScheduleId,
                    course,
                    branch,
                    weekday,
                    startTime,
                    endTime,
                    startDate,
                    endDate,
                    status,
                    com.dat.ai_receptionist_web.enums.Catalog.SessionType.STANDARD,
                    null
            );
        }
    }

    public record ScheduleByBranch(
            UUID courseScheduleId,
            Weekday weekday,
            LocalTime startTime,
            LocalTime endTime,
            LocalDate startDate,
            LocalDate endDate,
            ScheduleStatus status,
            SessionType sessionType
    ) {
    }
}
