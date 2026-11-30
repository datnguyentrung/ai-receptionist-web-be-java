package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingSocialAccountDTO {
    private MarketingSocialAccountDTO() {
    }
    public record CreateRequest(@NotNull MarketingPlatform platform, @NotBlank @Size(max=255) String externalAccountId,
    @NotBlank @Size(max=150) String displayName, UUID marketingTeamId, @Pattern(regexp="[a-zA-Z0-9_-]{1,80}") String credentialAlias)
    {
    }
    public record Response(UUID marketingSocialAccountId, MarketingPlatform platform, String externalAccountId, String displayName,
    UUID marketingTeamId, boolean active, LocalDateTime updatedAt, long version) {
    }
    public record StatusRequest(boolean active) {
    }
    public record Verification(String status, String detail) {
    }
}
