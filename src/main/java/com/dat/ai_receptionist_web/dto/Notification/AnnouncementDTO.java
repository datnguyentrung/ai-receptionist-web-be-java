package com.dat.ai_receptionist_web.dto.Notification;

import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Contract của module Manual Announcement. Thời gian là LocalDateTime theo Asia/Ho_Chi_Minh. */
public final class AnnouncementDTO {
    private AnnouncementDTO() {
    }

    /**
     * Target do client gửi. TENANT không cần id; ROLE dùng role code; BRANCH dùng id số; còn lại dùng UUID.
     * Tên hiển thị luôn do backend lấy từ DB.
     */
    public record TargetRef(@NotNull AnnouncementTargetType type, @Size(max = 64) String id) {
    }

    /** Request chung cho preview/send. userIds/roleCodes là contract legacy (deprecated), không dùng chung với targets. */
    public record Request(
            @NotBlank String title,
            @NotBlank String body,
            boolean urgent,
            @Valid List<TargetRef> targets,
            Set<AnnouncementAudienceType> audiences,
            String clientRequestId,
            @Deprecated Set<UUID> userIds,
            @Deprecated Set<String> roleCodes
    ) {
    }

    public record TargetView(AnnouncementTargetType type, String id, String displayName) {
    }

    public record TargetOption(AnnouncementTargetType type, String id, String displayName, String description,
                               Long branchId, String branchName, UUID courseId, String courseName,
                               Set<AnnouncementAudienceType> allowedAudiences) {
    }

    public record Limits(int maxTitleLength, int maxBodyLength, int maxTargets, int maxPageSize) {
    }

    public record Capabilities(boolean canSend, boolean canSendUrgent, boolean canReadAll, boolean canRetry,
                               boolean canReadOwn, Set<AnnouncementTargetType> allowedTargetTypes,
                               Set<AnnouncementAudienceType> allowedAudienceTypes, Limits limits) {
    }

    public record PreviewResponse(boolean canSend, int studentCount, int studentAccountCount, int guardianAccountCount,
                                  int staffAccountCount, int uniqueAccountCount, int recipientCount,
                                  int missingAccountStudentCount, int pushEligibleAccountCount, int noDeviceAccountCount,
                                  LocalDateTime resolvedAt, List<TargetView> targets, List<String> warnings) {
        /** Tương thích contract cũ {recipientCount}. */
        public int getRecipientCount() {
            return recipientCount;
        }
    }

    public record SendResponse(UUID announcementId, UUID notificationId, AnnouncementPublishStatus status,
                               int recipientCount, int uniqueAccountCount, int pushEligibleAccountCount,
                               LocalDateTime publishedAt, boolean idempotentReplay, boolean queued) {
    }

    public record Sender(UUID userId, UUID personId, String displayName) {
    }

    public record HistoryItem(UUID announcementId, String title, boolean urgent, Sender sender, String targetSummary,
                              AnnouncementPublishStatus status, long recipientCount, long uniqueAccountCount,
                              long readCount, long pushAcceptedCount, long pushFailedCount, LocalDateTime publishedAt) {
    }

    /** unit = ACCOUNT: một delivery unit cho mỗi tài khoản trong một announcement (COALESCED không tính). */
    public record PushStats(String unit, long total, long pending, long processing, long accepted, long failed,
                            long skipped) {
    }

    public record Statistics(long recipientCount, long uniqueAccountCount, long readRecipientCount,
                             long unreadRecipientCount, double readRate, PushStats push) {
    }

    public record Detail(UUID announcementId, UUID notificationId, String title, String body, boolean urgent,
                         AnnouncementPublishStatus status, Sender sender, List<TargetView> targets,
                         List<AnnouncementAudienceType> audiences, Statistics statistics,
                         LocalDateTime publishedAt, LocalDateTime completedAt) {
    }

    public record RecipientItem(UUID recipientId, UUID recipientUserId, String recipientDisplayName, UUID contextPersonId,
                                String contextPersonName, List<AnnouncementAudienceType> audienceTypes, boolean read,
                                LocalDateTime readAt, String pushStatus, String pushErrorCode) {
    }

    public record RetryResponse(UUID announcementId, int retryQueuedCount, AnnouncementPublishStatus status) {
    }
}
