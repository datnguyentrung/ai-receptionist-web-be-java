package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CourseDTO {
    private CourseDTO() {
    }

    public record CreateRequest(
            @NotNull(message = "At least one course schedule is required")
            List<CourseScheduleDTO.UpsertRequest> courseSchedules,

            @NotBlank(message = "Name is required")
            String name,

            @NotNull(message = "Level is required")
            ScheduleLevel level,

            int capacity,

            @NotNull(message = "Status is required")
            CourseStatus status
    ) {
    }

    public record UpdateRequest(
            @NotNull(message = "Name is required")
            String name,

            @NotNull(message = "Level is required")
            ScheduleLevel level,

            int capacity,
            @NotNull(message = "Status is required")
            CourseStatus status
    ) {
    }

    public record Capabilities(
            boolean canUpdate,
            boolean canDelete,
            boolean canManageSchedules,
            boolean canCreateSession,
            boolean canManageStaff
    ) {
    }

    public record Response(
            UUID courseId,
            List<CourseScheduleDTO.Response> courseSchedules,
            String name,
            ScheduleLevel level,

            int capacity,
            int currentStudentCount,

            CourseStatus status,
            LocalDate classSessionGeneratedUntil,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            boolean hasTrainingPlans,
            Capabilities capabilities
    ) {
        public Response(
                UUID courseId,
                List<CourseScheduleDTO.Response> courseSchedules,
                String name,
                ScheduleLevel level,
                int capacity,
                int currentStudentCount,
                CourseStatus status,
                LocalDate classSessionGeneratedUntil,
                LocalDateTime createdAt,
                LocalDateTime updatedAt
        ) {
            this(
                    courseId,
                    courseSchedules,
                    name,
                    level,
                    capacity,
                    currentStudentCount,
                    status,
                    classSessionGeneratedUntil,
                    createdAt,
                    updatedAt,
                    false,
                    null
            );
        }

        public Response withCapabilities(boolean hasTrainingPlans, Capabilities capabilities) {
            return new Response(
                    courseId,
                    courseSchedules,
                    name,
                    level,
                    capacity,
                    currentStudentCount,
                    status,
                    classSessionGeneratedUntil,
                    createdAt,
                    updatedAt,
                    hasTrainingPlans,
                    capabilities
            );
        }
    }

    public record SimpleResponse(
            UUID courseId,
            String name,
            ScheduleLevel level,
            int capacity,
            int currentStudentCount,
            CourseStatus status
    ) {
    }

    /**
     * Course summary for embedding in another resource; deliberately contains no schedules.
     */
    public record BriefResponse(
            UUID courseId,
            String name,
            ScheduleLevel level,

            int capacity,
            int currentStudentCount,

            CourseStatus status,
            LocalDate classSessionGeneratedUntil,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /**
     * Internal compatibility type while the session planner is migrated. Not exposed by CourseController.
     */
    public record ScheduleChangeRequest(
            UUID courseScheduleId,
            LocalDate effectiveFrom
    ) {
    }

    public record CourseScheduleChangeResponse(
            Response course,
            List<UUID> cancelledSessionIds,
            List<UUID> generatedSessionIds
    ) {
    }

}
