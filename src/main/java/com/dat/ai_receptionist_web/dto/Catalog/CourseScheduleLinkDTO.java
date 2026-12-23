package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public final class CourseScheduleLinkDTO {
    private CourseScheduleLinkDTO() {
    }

    public record CreateRequest(
            @NotNull UUID courseScheduleId,
            @NotNull SessionType sessionType,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }

    public record UpdateRequest(
            @NotNull SessionType sessionType,
            @NotNull ScheduleStatus status,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }

    public record Response(
            UUID courseScheduleLinkId,
            UUID courseId,
            CourseScheduleDTO.SimpleResponse courseSchedule,
            SessionType sessionType,
            ScheduleStatus status,
            LocalDate startDate,
            LocalDate endDate,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}
