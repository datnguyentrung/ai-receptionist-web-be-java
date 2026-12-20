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
    public record Capabilities(boolean canUpdate, boolean canManageMembers, boolean canAssignLeader) {}
    public record Response(UUID marketingTeamId, String name, String description, MarketingTeamStatus status, LocalDateTime createdAt,
    LocalDateTime updatedAt, long version, Capabilities capabilities) {
        public Response(UUID marketingTeamId, String name, String description, MarketingTeamStatus status, LocalDateTime createdAt,
                LocalDateTime updatedAt, long version) {
            this(marketingTeamId, name, description, status, createdAt, updatedAt, version, null);
        }

        public Response withCapabilities(Capabilities capabilities) {
            return new Response(marketingTeamId, name, description, status, createdAt, updatedAt, version, capabilities);
        }
    }
    public record StatusRequest(@NotNull MarketingTeamStatus status) {
    }
}
