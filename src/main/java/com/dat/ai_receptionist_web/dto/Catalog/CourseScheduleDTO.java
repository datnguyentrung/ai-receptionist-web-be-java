package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public final class CourseScheduleDTO {
    private CourseScheduleDTO() {
    }

    public record CreateRequest(
            @NotNull
            UUID courseId,
            @NotNull
            UUID classScheduleId,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType
    ) {
    }

    public record UpdateRequest(
            @NotNull
            UUID classScheduleId,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
            LocalDate effectiveFrom
    ) {
        public UpdateRequest(UUID classScheduleId, LocalDate startDate, LocalDate endDate,
                             ScheduleStatus status, com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType) {
            this(classScheduleId, startDate, endDate, status, sessionType, null);
        }
    }

    public record TypeChangePolicy(boolean requiresEffectiveDate, long enrollmentCount, long bookingCount,
                                   LocalDate suggestedEffectiveFrom) {}

    public record UpsertRequest(
            @NotNull
            UUID classScheduleId,
            @NotNull
            LocalDate startDate,
            LocalDate endDate,
            @NotNull
            ScheduleStatus status,
            @NotNull com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType
    ) {
    }

    public record Response(
            UUID courseScheduleId,
            UUID courseId,
            ClassScheduleDTO.Response classSchedule,
            java.util.List<CourseStaffAssignmentDTO.BriefResponse> staffAssignments,
            LocalDate startDate,
            LocalDate endDate,
            ScheduleStatus status,
            com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            UUID successorScheduleId
    ) {
        public Response(UUID courseScheduleId, UUID courseId, ClassScheduleDTO.Response classSchedule,
                        java.util.List<CourseStaffAssignmentDTO.BriefResponse> staffAssignments, LocalDate startDate,
                        LocalDate endDate, ScheduleStatus status, com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
                        LocalDateTime createdAt, LocalDateTime updatedAt) {
            this(courseScheduleId, courseId, classSchedule, staffAssignments, startDate, endDate, status, sessionType, createdAt, updatedAt, null);
        }
    }

    public record SimpleResponse(
            UUID courseScheduleId,
            CourseDTO.BriefResponse course,
            ClassScheduleDTO.SimpleResponse classSchedule,
            LocalDate startDate,
            LocalDate endDate,
            ScheduleStatus status,
            com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
            ClassSessionDTO.LearningProgress learningProgress,
            UUID successorScheduleId
    ) {
        public SimpleResponse(UUID courseScheduleId, CourseDTO.BriefResponse course,
                              ClassScheduleDTO.SimpleResponse classSchedule, LocalDate startDate,
                              LocalDate endDate, ScheduleStatus status, com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType,
                              ClassSessionDTO.LearningProgress learningProgress) {
            this(courseScheduleId, course, classSchedule, startDate, endDate, status, sessionType, learningProgress, null);
        }
        public SimpleResponse(UUID courseScheduleId, CourseDTO.BriefResponse course,
                              ClassScheduleDTO.SimpleResponse classSchedule, LocalDate startDate,
                              LocalDate endDate, ScheduleStatus status) {
            this(courseScheduleId, course, classSchedule, startDate, endDate, status, com.dat.ai_receptionist_web.enums.Catalog.SessionType.STANDARD, null);
        }
    }
}
