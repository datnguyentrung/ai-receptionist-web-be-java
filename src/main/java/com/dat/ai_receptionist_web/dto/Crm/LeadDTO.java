package com.dat.ai_receptionist_web.dto.Crm;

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
            @NotBlank @Size(max = 100) String fullName,
            @NotBlank @Size(max = 20) String phoneNumber,
            @Email @Size(max = 100) String email,
            @NotNull @PastOrPresent LocalDate birthDate,
            @NotNull LeadStatus status,
            UUID assignedUserId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime lastContactedAt,
            @Size(max = 1000) String note,
            UUID convertedPersonId,
            LocalDateTime convertedAt,
            UUID referredByUserId,
            UUID referredByPersonId,
            com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId,
            @Size(max=2048) String referralJourneyToken
    ) {
        public CreateRequest(String fullName,String phoneNumber,String email,LocalDate birthDate,LeadStatus status,UUID assignedUserId,LocalDateTime nextFollowUpAt,LocalDateTime lastContactedAt,String note,UUID convertedPersonId,LocalDateTime convertedAt,UUID referredByUserId,com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,UUID marketingContentId,String referralJourneyToken) {
            this(fullName,phoneNumber,email,birthDate,status,assignedUserId,nextFollowUpAt,lastContactedAt,note,convertedPersonId,convertedAt,referredByUserId,null,acquisitionSource,marketingContentId,referralJourneyToken);
        }
        public CreateRequest(String fullName,String phoneNumber,String email,LocalDate birthDate,LeadStatus status,UUID assignedUserId,LocalDateTime nextFollowUpAt,LocalDateTime lastContactedAt,String note,UUID convertedPersonId,LocalDateTime convertedAt) {
            this(fullName,phoneNumber,email,birthDate,status,assignedUserId,nextFollowUpAt,lastContactedAt,note,convertedPersonId,convertedAt,null,null,null,null);
        }
    }

    /** TBot may register an inquiry, never assign staff or mark itself converted/paid. */
    public record TbotCreateRequest(
        @NotBlank @Size(max=100) String fullName, @NotBlank @Size(max=20) String phoneNumber,
        @Email @Size(max=100) String email, @NotNull @PastOrPresent LocalDate birthDate,
        @Size(max=1000) String note,
        com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
        UUID marketingContentId, @Size(max=2048) String referralJourneyToken
    ) {}
    public record TbotReceipt(UUID leadId, com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel,
        String status, String message, String code) {
        public TbotReceipt(UUID leadId, com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel) {
            this(leadId, intakeChannel, "REGISTERED", "Thông tin ghi danh đã được ghi nhận.", "LEAD_REGISTERED");
        }
    }

    public record UpdateRequest(
            @NotBlank @Size(max = 100) String fullName,
            @NotBlank @Size(max = 20) String phoneNumber,
            @Email @Size(max = 100) String email,
            @NotNull @PastOrPresent LocalDate birthDate,
            @NotNull LeadStatus status,
            UUID assignedUserId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime lastContactedAt,
            @Size(max = 1000) String note,
            UUID convertedPersonId,
            LocalDateTime convertedAt,
            UUID referredByPersonId,
            com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId
    ) {
        public UpdateRequest(String fullName,String phoneNumber,String email,LocalDate birthDate,LeadStatus status,UUID assignedUserId,LocalDateTime nextFollowUpAt,LocalDateTime lastContactedAt,String note,UUID convertedPersonId,LocalDateTime convertedAt){this(fullName,phoneNumber,email,birthDate,status,assignedUserId,nextFollowUpAt,lastContactedAt,note,convertedPersonId,convertedAt,null,null,null);}
    }

    public record SimpleResponse(
            UUID leadId,
            String fullName,
            String phoneNumber,
            LeadStatus status,
            UUID assignedUserId,
            LocalDateTime nextFollowUpAt,
            LocalDateTime createdAt,
            LocalDate birthDate,
            com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            UUID referredByUserId,
            String referredByUserName,
            String assignedUserName,
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel,
            UUID tbotConversationId
    ) {
    }

    public record ListFilter(
            String search,
            LeadStatus status,
            com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel,
            Boolean tbotAssisted
    ) {
        public ListFilter(String search, LeadStatus status, com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource) {
            this(search,status,acquisitionSource,null,null);
        }
    }

    public record ReferrerOption(
            UUID userId,
            String displayName,
            String phoneNumber
    ) {
    }

    public record Response(
            UUID leadId,
            String fullName,
            String phoneNumber,
            String email,
            LocalDate birthDate,
            LeadStatus status,
            UUID assignedUserId,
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
            com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            UUID marketingContentId,
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel,
            UUID tbotConversationId
    ) {
    }
}
