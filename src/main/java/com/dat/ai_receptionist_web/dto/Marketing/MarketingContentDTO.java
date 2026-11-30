package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingContentDTO {
    private MarketingContentDTO() {
    }
    public record CreateRequest(@NotBlank @Size(max=2048) String canonicalUrl, @NotNull MarketingContentType contentType,
    @Size(max=255) String title, @PastOrPresent LocalDateTime publishedAt, UUID marketingTeamId, UUID marketingSocialAccountId,
    @NotNull UUID primaryUserId, @Size(max=100) Set<UUID> contributorUserIds, @Size(max=1000) String note)
    {
    }
    public record Response(UUID marketingContentId, UUID marketingTeamId, UUID marketingSocialAccountId, UUID primaryUserId,
    MarketingPlatform platform, MarketingContentType contentType, String canonicalUrl, String title, String note, LocalDateTime publishedAt,
    MarketingContentStatus status, Long viewCount, Long likeCount, Long commentCount, Long shareCount, Long reachCount,
    MarketingSyncStatus syncStatus, LocalDateTime lastSyncedAt, LocalDateTime nextSyncAt, String lastSyncError, long version) {
    }
    public record StatusRequest(@NotNull MarketingContentStatus status) {
    }
}
