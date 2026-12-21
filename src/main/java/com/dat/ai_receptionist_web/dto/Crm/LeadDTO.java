package com.dat.ai_receptionist_web.dto.Crm;

import com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource;
import com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public final class LeadDTO {
    private LeadDTO() {
    }

    public record CreateRequest(
            @NotBlank
            @Size(max = 100)
            String fullName,
            @NotBlank
            @Size(max = 20)
            String phoneNumber,
            @Email
            @Size(max = 100)
            String email,
            @NotNull
            @PastOrPresent
            LocalDate birthDate,
            @NotNull
            LeadStatus status,
            UUID assignedUserId,
            UUID assignedPersonId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime lastContactedAt,
            @Size(max = 1000)
            String note,
            UUID convertedPersonId,
            LocalDateTime convertedAt,
            UUID referredByUserId,
            UUID referredByPersonId,
            LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId,
            @Size(max = 2048)
            String referralJourneyToken
    ) {
    }

    /**
     * TBot may register an inquiry, never assign staff or mark itself converted/paid.
     */
    public record TbotCreateRequest(
            @NotBlank
            @Size(max = 100)
            String fullName,
            @NotBlank
            @Size(max = 20)
            String phoneNumber,
            @Email
            @Size(max = 100)
            String email,
            @NotNull
            @PastOrPresent
            LocalDate birthDate,
            @Size(max = 1000)
            String note,
            LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId,
            @Size(max = 2048)
            String referralJourneyToken
    ) {
    }

    public record TbotReceipt(
            UUID leadId,
            LeadIntakeChannel intakeChannel,
            String status,
            String message,
            String code
    ) {
    }

    public record UpdateRequest(
            @NotBlank
            @Size(max = 100)
            String fullName,
            @NotBlank
            @Size(max = 20)
            String phoneNumber,
            @Email
            @Size(max = 100)
            String email,
            @NotNull
            @PastOrPresent
            LocalDate birthDate,
            @NotNull
            LeadStatus status,
            UUID assignedUserId,
            UUID assignedPersonId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime lastContactedAt,
            @Size(max = 1000)
            String note,
            UUID convertedPersonId,
            LocalDateTime convertedAt,
            UUID referredByPersonId,
            LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId
    ) {
    }

    public record AssignRequest(
            UUID assignedUserId,
            UUID assignedPersonId
    ) {
    }

    public record SimpleResponse(
            UUID leadId,
            String fullName,
            String phoneNumber,
            LeadStatus status,
            UUID assignedUserId,
            UUID assignedPersonId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime createdAt,
            LocalDate birthDate,
            LeadAcquisitionSource acquisitionSource,
            UUID referredByUserId,
            String referredByPersonName,
            String assignedUserName,
            String assignedPersonName,
            LeadIntakeChannel intakeChannel,
            UUID tbotConversationId
    ) {
    }

    public record ListFilter(
            String search,
            LeadStatus status,
            LeadAcquisitionSource acquisitionSource,
            LeadIntakeChannel intakeChannel,
            Boolean tbotAssisted
    ) {
    }

    public record ReferrerOption(
            UUID userId,
            String displayName,
            String phoneNumber
    ) {
    }

    public record ConvertRequest(UUID convertedPersonId) {
    }

    public record Response(
            UUID leadId,
            String fullName,
            String phoneNumber,
            String email,
            LocalDate birthDate,
            LeadStatus status,
            UUID assignedUserId,
            UUID assignedPersonId,
            String assignedPersonName,
            LocalDateTime nextFollowUpAt,
            LocalDateTime lastContactedAt,
            String note,
            UUID convertedPersonId,
            LocalDateTime convertedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            UUID referredByUserId,
            UUID referredByPersonId,
            String referredByPersonName,
            LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId,
            LeadIntakeChannel intakeChannel,
            UUID tbotConversationId
    ) {
    }
}
