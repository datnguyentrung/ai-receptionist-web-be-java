package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingTeamDTO {
    private MarketingTeamDTO() {
    }
    public record CreateRequest(@NotBlank @Size(max=100) String name, @Size(max=500) String description) {
    }
    public record Response(UUID marketingTeamId, String name, String description, MarketingTeamStatus status, LocalDateTime createdAt,
    LocalDateTime updatedAt, long version) {
    }
    public record StatusRequest(@NotNull MarketingTeamStatus status) {
    }
}
