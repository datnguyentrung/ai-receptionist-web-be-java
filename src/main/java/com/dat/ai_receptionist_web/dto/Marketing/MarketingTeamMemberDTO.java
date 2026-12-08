package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingTeamMemberDTO {
    private MarketingTeamMemberDTO() {
    }
    public record CreateRequest(@NotNull UUID userId, @NotNull UUID personId, @NotNull MarketingTeamMemberRole role) {
    }
    public record Response(UUID marketingTeamMemberId, UUID marketingTeamId, UUID userId, UUID personId,
    String fullName, MarketingTeamMemberRole role, LocalDateTime joinedAt, LocalDateTime leftAt) {
    }
    public record RoleRequest(@NotNull MarketingTeamMemberRole role) {
    }
    public record LeaderRequest(@NotNull UUID userId) {
    }
}
