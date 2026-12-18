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

    /**
     * Request chung cho preview/send. userIds/roleCodes là contract legacy (deprecated), không dùng chung với targets.
     * {@code previewToken} tùy chọn (chỉ có ý nghĩa với send); không thuộc idempotency fingerprint.
     */
    public record Request(
            @NotBlank String title,
            @NotBlank String body,
            boolean urgent,
            @Valid List<TargetRef> targets,
            Set<AnnouncementAudienceType> audiences,
            String clientRequestId,
            @Deprecated Set<UUID> userIds,
            @Deprecated Set<String> roleCodes,
            @Size(max = 2048) String previewToken
    ) {
        /** Tương thích contract cũ (không có previewToken). */
        public Request(String title, String body, boolean urgent, List<TargetRef> targets,
                       Set<AnnouncementAudienceType> audiences, String clientRequestId, Set<UUID> userIds,
                       Set<String> roleCodes) {
            this(title, body, urgent, targets, audiences, clientRequestId, userIds, roleCodes, null);
        }
    }

    public record TargetView(AnnouncementTargetType type, String id, String displayName) {
    }

    /**
     * Một target trong danh sách chọn. Các trường có cấu trúc là nullable theo loại target; mobile KHÔNG parse
     * {@code description}. startTime/endTime "HH:mm", sessionDate "yyyy-MM-dd", weekday = tên enum (MONDAY...).
     */
    public record TargetOption(AnnouncementTargetType type, String id, String displayName, String description,
                               Long branchId, String branchName, UUID courseId, String courseName,
                               Set<AnnouncementAudienceType> allowedAudiences,
                               String status, String weekday, String startTime, String endTime, String sessionDate,
                               String sessionStatus, UUID courseScheduleId, String branchAddress, String studentCode,
                               String roleCode, boolean selectable, String disabledReason) {
        public TargetOption withSelectable(boolean selectable, String disabledReason) {
            return new TargetOption(type, id, displayName, description, branchId, branchName, courseId, courseName,
                    allowedAudiences, status, weekday, startTime, endTime, sessionDate, sessionStatus, courseScheduleId,
                    branchAddress, studentCode, roleCode, selectable, disabledReason);
        }
    }

    public record Limits(int maxTitleLength, int maxBodyLength, int maxTargets, int maxPageSize) {
    }

    /**
     * Quyền của người gọi trên một target cụ thể (cũng là phần tử của {@link ValidateTargetsResponse#targets()}).
     * {@code allowed} = có thể GỬI tới target (bằng {@code canSend}). Target không tồn tại, ngoài phạm vi hoặc thuộc
     * tenant khác đều trả cùng {@code allowed=false, denialCode=ANNOUNCEMENT_ACCESS_DENIED, displayName=null}.
     */
    public record TargetAccess(AnnouncementTargetType type, String id, String displayName, boolean allowed,
                               boolean canSend, boolean canReadHistory,
                               Set<AnnouncementAudienceType> allowedAudiences, String denialCode) {
    }

    public record Capabilities(boolean canSend, boolean canSendUrgent, boolean canReadAll, boolean canRetry,
                               boolean canReadOwn, Set<AnnouncementTargetType> allowedTargetTypes,
                               Set<AnnouncementAudienceType> allowedAudienceTypes, Limits limits,
                               boolean canReadAssigned, boolean canRemindUnread, boolean canRevoke,
                               boolean canSchedule, boolean canManageTemplates, TargetAccess targetAccess) {
        public Capabilities withTargetAccess(TargetAccess access) {
            return new Capabilities(canSend, canSendUrgent, canReadAll, canRetry, canReadOwn, allowedTargetTypes,
                    allowedAudienceTypes, limits, canReadAssigned, canRemindUnread, canRevoke, canSchedule,
                    canManageTemplates, access);
        }
    }

    public record ValidateTargetsRequest(@NotNull @Valid List<TargetRef> targets) {
    }

    public record ValidateTargetsResponse(boolean canSend, boolean canSendUrgent,
                                          Set<AnnouncementAudienceType> allowedAudiences, List<TargetAccess> targets) {
    }

    /** previewToken/previewExpiresAt chỉ có khi canSend=true và tính năng token được bật; ngược lại null. */
    public record PreviewResponse(boolean canSend, int studentCount, int studentAccountCount, int guardianAccountCount,
                                  int staffAccountCount, int uniqueAccountCount, int recipientCount,
                                  int missingAccountStudentCount, int pushEligibleAccountCount, int noDeviceAccountCount,
                                  LocalDateTime resolvedAt, List<TargetView> targets, List<String> warnings,
                                  String previewToken, LocalDateTime previewExpiresAt) {
        /** Tương thích contract cũ {recipientCount}. */
        public int getRecipientCount() {
            return recipientCount;
        }

        public PreviewResponse withToken(String token, LocalDateTime expiresAt) {
            return new PreviewResponse(canSend, studentCount, studentAccountCount, guardianAccountCount, staffAccountCount,
                    uniqueAccountCount, recipientCount, missingAccountStudentCount, pushEligibleAccountCount,
                    noDeviceAccountCount, resolvedAt, targets, warnings, token, expiresAt);
        }
    }

    public record SendResponse(UUID announcementId, UUID notificationId, AnnouncementPublishStatus status,
                               int recipientCount, int uniqueAccountCount, int pushEligibleAccountCount,
                               LocalDateTime publishedAt, boolean idempotentReplay, boolean queued) {
    }

    /** Kết quả tra cứu theo clientRequestId (phục hồi khi mất response của send). */
    public record RequestStatusResponse(UUID clientRequestId, UUID announcementId, UUID notificationId,
                                        AnnouncementPublishStatus status, int recipientCount, int uniqueAccountCount) {
    }

    public record Sender(UUID userId, UUID personId, String displayName) {
    }

    public record HistoryItem(UUID announcementId, String title, boolean urgent, Sender sender, String targetSummary,
                              AnnouncementPublishStatus status, long recipientCount, long uniqueAccountCount,
                              long readCount, long pushAcceptedCount, long pushFailedCount, LocalDateTime publishedAt,
                              LocalDateTime revokedAt) {
    }

    /** unit = ACCOUNT: một delivery unit cho mỗi tài khoản trong một announcement (COALESCED không tính). */
    public record PushStats(String unit, long total, long pending, long processing, long accepted, long failed,
                            long skipped) {
    }

    public record Statistics(long recipientCount, long uniqueAccountCount, long readRecipientCount,
                             long unreadRecipientCount, double readRate, PushStats push) {
    }

    /**
     * Hành động khả dụng cho announcement này, tính ở server theo quyền + trạng thái. Revoke/remind (Phase 5) hiện luôn
     * tắt: canRevoke=false, canRemindUnread=false, nextRemindAvailableAt=null, remindCount=0, remindMax=0.
     */
    public record Actions(boolean canRetry, int retryableFailedCount, boolean canRevoke, boolean canRemindUnread,
                          LocalDateTime nextRemindAvailableAt, int remindCount, int remindMax) {
    }

    public record Detail(UUID announcementId, UUID notificationId, String title, String body, boolean urgent,
                         AnnouncementPublishStatus status, Sender sender, List<TargetView> targets,
                         List<AnnouncementAudienceType> audiences, Statistics statistics,
                         LocalDateTime publishedAt, LocalDateTime completedAt, Actions actions, Lifecycle lifecycle) {
    }

    /** Vòng đời thu hồi (độc lập với status giao push). revokedAt/revokedByName/revokeReason null khi chưa thu hồi. */
    public record Lifecycle(boolean revoked, LocalDateTime revokedAt, String revokedByName, String revokeReason) {
    }

    /** Tạo/sửa lịch. scheduledAt là giờ địa phương Asia/Ho_Chi_Minh ("yyyy-MM-ddTHH:mm:ss"), không kèm offset. */
    public record ScheduleRequest(@jakarta.validation.constraints.NotBlank String title,
                                  @jakarta.validation.constraints.NotBlank String body, boolean urgent,
                                  @jakarta.validation.constraints.NotEmpty @Valid List<TargetRef> targets,
                                  Set<AnnouncementAudienceType> audiences,
                                  @jakarta.validation.constraints.NotBlank String scheduledAt, String clientRequestId) {
    }

    /** status: SCHEDULED | PROCESSING | SENT | CANCELED | FAILED. announcementId chỉ có khi SENT; failureReason khi FAILED. */
    public record ScheduledAnnouncement(UUID scheduleId, String status, LocalDateTime scheduledAt, String title, String body,
                                        boolean urgent, List<TargetRef> targets, Set<AnnouncementAudienceType> audiences,
                                        String failureReason, UUID announcementId, UUID createdByUserId,
                                        LocalDateTime createdAt, LocalDateTime executedAt, LocalDateTime canceledAt,
                                        boolean canEdit, boolean canCancel) {
    }

    public record RemindRequest(@jakarta.validation.constraints.NotBlank String clientRequestId, String channel) {
    }

    /** targetedAccountCount = số tài khoản được xếp lại hàng đợi (push thực tế còn tùy preferences/thiết bị ở worker). */
    public record RemindResponse(UUID announcementId, UUID clientRequestId, int targetedAccountCount, int remindCount,
                                 int remindMax, LocalDateTime nextRemindAvailableAt, boolean idempotentReplay) {
    }

    public record RevokeRequest(@jakarta.validation.constraints.NotBlank @Size(min = 5, max = 500) String reason,
                                String clientRequestId) {
    }

    /** alreadyRevoked=true khi gọi lặp (idempotent): trả trạng thái hiện tại, không đổi gì. */
    public record RevokeResponse(UUID announcementId, boolean revoked, boolean alreadyRevoked, LocalDateTime revokedAt,
                                 String revokeReason, int skippedPendingPushCount) {
    }

    public record RecipientItem(UUID recipientId, UUID recipientUserId, String recipientDisplayName, UUID contextPersonId,
                                String contextPersonName, List<AnnouncementAudienceType> audienceTypes, boolean read,
                                LocalDateTime readAt, String pushStatus, String pushErrorCode) {
    }

    public record RetryResponse(UUID announcementId, int retryQueuedCount, AnnouncementPublishStatus status) {
    }
}
