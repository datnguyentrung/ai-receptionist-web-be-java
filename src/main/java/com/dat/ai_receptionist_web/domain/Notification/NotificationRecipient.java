package com.dat.ai_receptionist_web.domain.Notification;


import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Trạng thái gửi và đọc thông báo của từng người nhận.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "notification_recipient", schema = "notification", indexes = {
        @Index(name = "idx_notification_recipient_user", columnList = "recipient_user_id"),
        @Index(name = "idx_notification_recipient_inbox_context",
                columnList = "recipient_user_id,context_person_id,created_at DESC,notification_recipient_id DESC"),
        @Index(name = "idx_notification_recipient_unread_context",
                columnList = "recipient_user_id,context_person_id,created_at DESC,notification_recipient_id DESC")
})
public class NotificationRecipient extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi người nhận thông báo.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "notification_recipient_id", nullable = false, updatable = false)
    private UUID notificationRecipientId;

    /**
     * Thông báo được gửi đến người nhận.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false)
    private Notification notification;

    /**
     * Tài khoản người dùng nhận thông báo.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_user_id", nullable = false)
    private User recipientUser;

    /**
     * Hồ sơ cá nhân làm ngữ cảnh hiển thị của thông báo.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "context_person_id")
    private Person contextPerson;

    /**
     * Cho biết người nhận đã đọc thông báo hay chưa.
     */
    @Column(name = "read", nullable = false)
    private boolean read;

    /**
     * Thời điểm người nhận đọc thông báo.
     */
    @Column(name = "read_at")
    private LocalDateTime readAt;

    /**
     * Thời điểm thông báo được gửi thành công đến người nhận.
     */
    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    /**
     * Trạng thái gửi và xử lý thông báo của người nhận.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "notification_recipient_status", nullable = false, length = 30)
    private NotificationRecipientStatus notificationRecipientStatus;

    /** Snapshot nhóm đối tượng (STUDENT,GUARDIAN,STAFF,DIRECT) lúc gửi; null với thông báo cũ. */
    @Column(name = "audience_types", length = 60)
    private String audienceTypes;

    /** Trạng thái push bền vững; null nghĩa là recipient không đi qua announcement worker. */
    @Enumerated(EnumType.STRING)
    @Column(name = "push_status", length = 20)
    private com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus pushStatus;

    /**
     * Số lần đã thử gửi push cho người nhận.
     */
    @Builder.Default
    @Column(name = "push_attempt_count", nullable = false)
    private int pushAttemptCount = 0;

    /**
     * Số lần thử gửi push tối đa cho phép.
     */
    @Builder.Default
    @Column(name = "push_attempt_limit", nullable = false)
    private int pushAttemptLimit = 5;

    /**
     * Thời điểm dự kiến thử lại việc gửi push tiếp theo.
     */
    @Column(name = "push_next_attempt_at")
    private LocalDateTime pushNextAttemptAt;

    /**
     * Thời điểm thử gửi push gần nhất.
     */
    @Column(name = "push_last_attempt_at")
    private LocalDateTime pushLastAttemptAt;

    /**
     * Mã lỗi của lần thử gửi push gần nhất (nếu thất bại).
     */
    @Column(name = "push_last_error_code", length = 40)
    private String pushLastErrorCode;

    /**
     * Thời điểm hết hạn khóa xử lý (lease) của worker gửi push.
     */
    @Column(name = "push_lease_until")
    private LocalDateTime pushLeaseUntil;

    /**
     * Mã token định danh phiên khóa xử lý (lease) của worker gửi push.
     */
    @Column(name = "push_lease_token")
    private UUID pushLeaseToken;

    /**
     * Thời điểm cổng gửi push (FCM) tiếp nhận thông báo thành công.
     */
    @Column(name = "push_accepted_at")
    private LocalDateTime pushAcceptedAt;

    /** true ⇒ dòng được xếp lại hàng đợi để NHẮC người chưa đọc; worker kiểm tra lại "còn chưa đọc" trước khi gửi. */
    @Column(name = "remind_pending", nullable = false)
    @Builder.Default
    private boolean remindPending = false;

    /**
     * Thời điểm bản ghi được tạo.
     */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Thời điểm bản ghi được cập nhật gần nhất.
     */
    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
