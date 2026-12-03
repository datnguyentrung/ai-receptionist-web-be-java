package com.dat.ai_receptionist_web.dto.Training;

import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Security.UserDTO;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.UUID;

public final class LeaveRequestDTO {
    private LeaveRequestDTO() {}
    public record CreateRequest(@NotNull UUID personId, @NotNull UUID classSessionId,
                                @NotNull LeaveRequestPurpose purpose, @NotBlank @Size(max = 1000) String reason) {}
    public record ReviewCommand(@Size(max = 1000) String reviewNote) {}
    public record Response(UUID leaveRequestId, PersonDTO.Response person, ClassSessionDTO.Response classSession,
                           LeaveRequestPurpose purpose, String reason, LeaveRequestStatus status,
                           UserDTO.SimpleResponse createdByUser, UserDTO.SimpleResponse reviewedByUser,
                           LocalDateTime reviewedAt, String reviewNote, LocalDateTime createdAt, LocalDateTime updatedAt) {}
    public record SimpleResponse(UUID leaveRequestId, PersonDTO.SimpleResponse person,
                                 ClassSessionDTO.SimpleResponse classSession, LeaveRequestPurpose purpose,
                                 LeaveRequestStatus status, LocalDateTime reviewedAt) {}
}
