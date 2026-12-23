package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class CourseScheduleLinkDTO {
    private CourseScheduleLinkDTO() {
    }

    public record CreateRequest(
            @NotEmpty List<@NotNull UUID> courseScheduleIds,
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

    public record DeleteRequest(
            @NotEmpty List<@NotNull UUID> linkIds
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
