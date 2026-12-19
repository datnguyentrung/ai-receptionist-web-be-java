package com.dat.ai_receptionist_web.domain.Notification;


import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Nội dung thông báo được gửi đến một hoặc nhiều người dùng.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "notification", schema = "notification")
public class Notification extends TenantScopedEntity {
    /** Mã định danh duy nhất của thông báo. */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    /** Tiêu đề của thông báo. */
    @Column(name = "title", nullable = false, length = 150)
    private String title;

    /** Nội dung chính của thông báo. */
    @Column(name = "body", nullable = false, length = 1000)
    private String body;

    /** Loại nghiệp vụ của thông báo. */
    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, length = 40)
    private NotificationType notificationType;

    /** Loại đối tượng nghiệp vụ được thông báo tham chiếu đến. */
    @Column(name = "reference_type", length = 100)
    private String referenceType;

    /** Mã định danh của đối tượng nghiệp vụ được thông báo tham chiếu đến. */
    @Column(name = "reference_id", length = 100)
    private String referenceId;

    /** Dữ liệu bổ sung của thông báo, thường được lưu dưới dạng JSON. */
    @Column(name = "payload", columnDefinition = "text")
    private String payload;

    /** Mã định danh mẫu thông báo (82 Key) nếu phát sinh từ NotificationEngine. */
    @Column(name = "notification_key", length = 80)
    private String notificationKey;

    /** Khóa chống trùng nguyên tử theo tenant + sự kiện nghiệp vụ. */
    @Column(name = "occurrence_key", length = 200)
    private String occurrenceKey;

    /** Người gửi announcement thủ công (null với thông báo tự động). */
    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    /**
     * Mã định danh hồ sơ cá nhân của người tạo thông báo (nếu có).
     */
    @Column(name = "created_by_person_id")
    private UUID createdByPersonId;

    /** Snapshot phạm vi/đối tượng tại thời điểm phát hành (jsonb). */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "audience_spec", columnDefinition = "jsonb")
    private String audienceSpec;

    /** Khóa idempotency do client sinh; unique theo (tenant, sender). */
    @Column(name = "client_request_id")
    private UUID clientRequestId;

    /** SHA-256 nội dung nghiệp vụ của request, phân biệt replay với conflict. */
    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    /**
     * Thời điểm thông báo được phát hành.
     */
    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    /**
     * Trạng thái phát hành push của announcement.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "publish_status", length = 20)
    private com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus publishStatus;

    /**
     * Thời điểm quá trình phát hành push hoàn tất.
     */
    @Column(name = "publish_completed_at")
    private LocalDateTime publishCompletedAt;

    /** Thu hồi announcement (độc lập publish_status). Dòng bị thu hồi bị ẩn khỏi inbox, không xóa vật lý. */
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    /**
     * Mã định danh tài khoản người dùng đã thu hồi thông báo.
     */
    @Column(name = "revoked_by_user_id")
    private UUID revokedByUserId;

    /**
     * Lý do thu hồi thông báo.
     */
    @Column(name = "revoke_reason", length = 500)
    private String revokeReason;

    /** Thời điểm thông báo được tạo. */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
