package com.dat.ai_receptionist_web.dto.Finance;

import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import jakarta.validation.constraints.*;

import java.util.UUID;
import java.util.List;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;

public final class CoursePurchaseDTO {
    private CoursePurchaseDTO() {
    }

    public record CreateRequest(
            @NotNull
            UUID studentPersonId,
            @NotNull
            UUID trainingPlanId,
            @NotNull
            UUID debitTransactionId
    ) {
    }

    public record UpdateRequest(
            @NotNull
            UUID studentPersonId,
            @NotNull
            UUID trainingPlanId,
            @NotNull
            UUID debitTransactionId
    ) {
    }

    public record Response(
            UUID coursePurchaseId,
            PersonDTO.Response studentPerson,
            UUID trainingPlanId,
            UUID debitTransactionId
    ) {
    }

    public record SimpleResponse(
            UUID coursePurchaseId,
            PersonDTO.SimpleResponse studentPerson,
            UUID trainingPlanId,
            UUID debitTransactionId
    ) {
    }

    public record BriefResponse(
            UUID coursePurchaseId,
            UUID studentEnrollmentId,
            UUID trainingPlanId,
            String trainingPlanName,
            UUID debitTransactionId,
            LocalDateTime purchasedAt,
            LocalDate startDate,
            LocalDate endDate,
            StudentEnrollmentStatus enrollmentStatus
    ) {}

    public record CoursePurchaseHistoryGroupResponse(
            CourseDTO.BriefResponse course,
            List<BriefResponse> purchases
    ) {}
}
