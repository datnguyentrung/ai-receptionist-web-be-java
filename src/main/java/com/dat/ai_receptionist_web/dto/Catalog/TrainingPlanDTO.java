package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class TrainingPlanDTO {
    private TrainingPlanDTO() {
    }

    public record CreateRequest(
            @NotNull UUID courseId,
            @PositiveOrZero int requiredSessionsPerWeek,
            @PositiveOrZero int standardSessionsPerWeek,
            @Positive
            int durationMonths,
            @Positive
            int includedSessionCount,
            @NotNull
            @PositiveOrZero
            BigDecimal basePrice,
            @NotNull
            @PositiveOrZero
            BigDecimal finalPrice,
            @NotNull
            TrainingPlanStatus status
    ) {
    }

    public record UpdateRequest(
            @NotNull UUID courseId,
            @PositiveOrZero int requiredSessionsPerWeek,
            @PositiveOrZero int standardSessionsPerWeek,
            @Positive
            int durationMonths,
            @Positive
            int includedSessionCount,
            @NotNull
            @PositiveOrZero
            BigDecimal basePrice,
            @NotNull
            @PositiveOrZero
            BigDecimal finalPrice,
            @NotNull
            TrainingPlanStatus status
    ) {
    }

    public record BriefResponse(
            UUID trainingPlanId,
            CourseDTO.BriefResponse course,
            int requiredSessionsPerWeek,
            int standardSessionsPerWeek,
            ScheduleLevel level,
            TrainingPlanStatus status
    ) {
    }

    public record Capabilities(
            boolean canUpdate,
            boolean canEditStructure,
            boolean canDelete
    ) {
    }

    public record SimpleResponse(
            UUID trainingPlanId,
            CourseDTO.BriefResponse course,
            int requiredSessionsPerWeek,
            int standardSessionsPerWeek,
            ScheduleLevel level,
            int durationMonths,
            int includedSessionCount,
            BigDecimal basePrice,
            BigDecimal finalPrice,
            TrainingPlanStatus status,
            boolean configurationLocked,
            Capabilities capabilities
    ) {
        public SimpleResponse(
                UUID trainingPlanId,
                CourseDTO.BriefResponse course,
                int requiredSessionsPerWeek,
                int standardSessionsPerWeek,
                ScheduleLevel level,
                int durationMonths,
                int includedSessionCount,
                BigDecimal basePrice,
                BigDecimal finalPrice,
                TrainingPlanStatus status
        ) {
            this(
                    trainingPlanId,
                    course,
                    requiredSessionsPerWeek,
                    standardSessionsPerWeek,
                    level,
                    durationMonths,
                    includedSessionCount,
                    basePrice,
                    finalPrice,
                    status,
                    false,
                    null
            );
        }

        public SimpleResponse withCapabilities(boolean configurationLocked, Capabilities capabilities) {
            return new SimpleResponse(
                    trainingPlanId,
                    course,
                    requiredSessionsPerWeek,
                    standardSessionsPerWeek,
                    level,
                    durationMonths,
                    includedSessionCount,
                    basePrice,
                    finalPrice,
                    status,
                    configurationLocked,
                    capabilities
            );
        }
    }

    public record Response(
            UUID trainingPlanId,
            CourseDTO.BriefResponse course,
            int requiredSessionsPerWeek,
            int standardSessionsPerWeek,
            ScheduleLevel level,
            int durationMonths,
            int includedSessionCount,
            BigDecimal basePrice,
            BigDecimal finalPrice,
            TrainingPlanStatus status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<TrainingPlanAddonDTO.SimpleResponse> addons
    ) {
    }
}
