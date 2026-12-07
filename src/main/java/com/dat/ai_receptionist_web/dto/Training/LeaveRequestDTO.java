package com.dat.ai_receptionist_web.dto.Training;

import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Security.UserDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class LeaveRequestDTO {
    private LeaveRequestDTO() {}
    public record CreateRequest(@NotNull UUID personId, @NotNull UUID classSessionId,
                                @NotNull LeaveRequestPurpose purpose, UUID makeupClassSessionId,
                                Boolean acceptForfeit, @NotBlank @Size(max = 1000) String reason) {}
    public record ReviewCommand(@Size(max = 1000) String reviewNote) {}
    public record MakeupOption(UUID classSessionId, UUID courseId, String courseName,
                               LocalDate sessionDate, LocalTime startTime, LocalTime endTime,
                               String locationName, SessionType sessionType, int remainingCapacity) {}
    public record MakeupOptionsResponse(UUID studentEnrollmentId, UUID courseId, String courseName,
                                        String trainingPlanLabel, int durationMonths, SessionType leaveSessionType,
                                        List<MakeupOption> options) {}
    public record PendingCountResponse(long pendingCount) {}
    public record Response(UUID leaveRequestId, PersonDTO.Response person, ClassSessionDTO.Response classSession,
                           ClassSessionDTO.Response makeupClassSession, UUID studentEnrollmentId,
                           String trainingPlanLabel, String leaveLocationName, SessionType leaveSessionType,
                           String makeupLocationName, SessionType makeupSessionType,
                           LeaveRequestPurpose purpose, String reason,
                           boolean acceptForfeit, LeaveRequestStatus status,
                           UserDTO.SimpleResponse createdByUser, UserDTO.SimpleResponse reviewedByUser,
                           LocalDateTime reviewedAt, String reviewNote, LocalDateTime createdAt, LocalDateTime updatedAt) {}
    public record SimpleResponse(UUID leaveRequestId, PersonDTO.SimpleResponse person,
                                 ClassSessionDTO.SimpleResponse classSession,
                                 ClassSessionDTO.SimpleResponse makeupClassSession,
                                 LeaveRequestPurpose purpose, boolean acceptForfeit,
                                 LeaveRequestStatus status, LocalDateTime reviewedAt, LocalDateTime createdAt) {}
}
