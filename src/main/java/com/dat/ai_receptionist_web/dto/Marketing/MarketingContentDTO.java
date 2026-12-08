package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.time.*;
import java.util.*;
public final class MarketingContentDTO {
    public static final int TITLE_MAX_LENGTH = 200;
    private MarketingContentDTO() {
    }
    public record CreateRequest(@NotBlank @Size(max=2048) String canonicalUrl, @NotNull MarketingContentType contentType,
    @Size(max=TITLE_MAX_LENGTH, message="Tiêu đề tối đa 200 ký tự") String title, @PastOrPresent LocalDateTime publishedAt, UUID marketingTeamId, UUID marketingSocialAccountId,
    @NotNull UUID primaryUserId, @Size(max=100) Set<UUID> contributorUserIds, @Size(max=1000) String note, @Size(max=255) String externalPostId, @NotNull UUID primaryPersonId, @Valid @Size(max=100) List<Contributor> contributors)
    {
        public CreateRequest(String canonicalUrl, MarketingContentType contentType, String title, LocalDateTime publishedAt, UUID marketingTeamId, UUID marketingSocialAccountId, UUID primaryUserId, Set<UUID> contributorUserIds, String note, String externalPostId) {
            this(canonicalUrl,contentType,title,publishedAt,marketingTeamId,marketingSocialAccountId,primaryUserId,contributorUserIds,note,externalPostId,null,List.of());
        }
        public CreateRequest(String canonicalUrl, MarketingContentType contentType, String title, LocalDateTime publishedAt,
            UUID marketingTeamId, UUID marketingSocialAccountId, UUID primaryUserId, Set<UUID> contributorUserIds, String note) {
            this(canonicalUrl,contentType,title,publishedAt,marketingTeamId,marketingSocialAccountId,primaryUserId,contributorUserIds,note,null);
        }
    }
    public record Contributor(@NotNull UUID userId, @NotNull UUID personId) {}
    public record Response(UUID marketingContentId, UUID marketingTeamId, UUID marketingSocialAccountId, UUID primaryUserId,
    MarketingPlatform platform, MarketingContentType contentType, String canonicalUrl, String title, String note, LocalDateTime publishedAt,
    MarketingContentStatus status, Long viewCount, Long likeCount, Long commentCount, Long shareCount, Long reachCount,
    MarketingSyncStatus syncStatus, LocalDateTime lastSyncedAt, LocalDateTime nextSyncAt, String lastSyncError, long version, String externalPostId, String thumbnailUrl, UUID primaryPersonId, String primaryPersonName, OffsetDateTime nextManualSyncAt, OffsetDateTime serverTime) {
    }
    public record StatusRequest(@NotNull MarketingContentStatus status) {
    }
    public record PatchRequest(
            @Size(max = 2048) String canonicalUrl,
            @Size(max = 255) String externalPostId,
            MarketingContentType contentType,
            @Size(max = TITLE_MAX_LENGTH, message = "Tiêu đề tối đa 200 ký tự") String title,
            @Size(max = 1000) String note,
            UUID marketingTeamId,
            UUID marketingSocialAccountId,
            UUID primaryUserId,
            UUID primaryPersonId) {
    }
}
