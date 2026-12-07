package com.dat.ai_receptionist_web.dto.Marketing;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.*;
public final class MarketingSocialAccountDTO {
    private MarketingSocialAccountDTO() {}
    public record CreateRequest(@NotNull MarketingPlatform platform,
        @NotBlank @Size(max=255) String externalAccountId, @NotBlank @Size(max=150) String displayName,
        @NotNull @Size(max=100) Set<@NotNull UUID> marketingTeamIds,
        @Size(max=16384) String accessToken) {
        @Override public String toString() { return "SocialAccountRequest[REDACTED]"; }
    }
    public record Response(UUID marketingSocialAccountId, MarketingPlatform platform, String externalAccountId,
        String displayName, Set<UUID> marketingTeamIds, boolean hasToken, boolean active, LocalDateTime updatedAt, long version) {}
    public record TokenRequest(@NotBlank @Size(max=16384) String accessToken) {
        @Override public String toString() { return "TokenRequest[REDACTED]"; }
    }
    public record ResolveRequest(@NotBlank @Size(max=2048) String canonicalUrl,
        @Size(max=255) String externalPostId) {}
    public record StatusRequest(boolean active) {}
    public record Verification(String status, String detail) {}
    public record InspectTokenRequest(
        @NotNull MarketingPlatform platform,
        @NotBlank @Size(max=16384) String accessToken,
        @Size(max=255) String externalAccountId) {
        @Override public String toString() { return "InspectTokenRequest[REDACTED]"; }
    }
    public record InspectTokenResponse(
        boolean valid,
        String status,
        String detail,
        String externalAccountId,
        String displayName,
        String avatarUrl,
        List<String> permissions) {}
}
