package com.dat.ai_receptionist_web.dto.Core;

import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Core.BranchStatus;

import java.time.LocalDate;
import java.util.List;

public final class BranchDTO {
    private BranchDTO() {
    }

    public record CreateRequest(
            @NotNull
            String name,
            @NotNull
            String address,
            @NotNull
            String hotline,
            @NotNull
            LocalDate openedDate,
            BranchLocation branchLocation,
            @NotNull
            BranchStatus status
    ) {
    }

    public record UpdateRequest(
            @NotNull
            String name,
            @NotNull
            String address,
            @NotNull
            String hotline,
            @NotNull
            LocalDate openedDate,
            BranchLocation branchLocation,
            @NotNull
            BranchStatus status
    ) {
    }

    public record Response(
            Long branchId,
            String name,
            String address,
            String hotline,
            LocalDate openedDate,
            BranchLocation branchLocation,
            BranchStatus status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,

            List<CourseScheduleDTO.ScheduleByBranch> courseSchedules
    ) {
    }

    public record SimpleResponse(
            Long branchId,
            String name,
            String address,
            String hotline,
            BranchLocation branchLocation,
            BranchStatus status
    ) {
    }
}
