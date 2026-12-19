package com.dat.ai_receptionist_web.domain.Notification;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/** Audit + idempotency cho hành động trên announcement (REMIND). Unique (tenant, notification, action, clientRequestId). */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "announcement_action_log", schema = "notification")
public class AnnouncementActionLog extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi nhật ký hành động announcement.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "announcement_action_log_id", nullable = false, updatable = false)
    private UUID announcementActionLogId;

    /**
     * Mã định danh của thông báo (announcement) được thực hiện hành động.
     */
    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    /**
     * Tên hành động thực hiện trên announcement (ví dụ: REMIND).
     */
    @Column(name = "action", nullable = false, length = 30, updatable = false)
    private String action;

    /**
     * Khóa idempotency do client gửi lên để tránh thực hiện trùng lặp hành động.
     */
    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;

    /**
     * Mã định danh tài khoản người dùng thực hiện hành động.
     */
    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    /**
     * Số lượng tài khoản người nhận bị tác động bởi hành động.
     */
    @Column(name = "affected_account_count", nullable = false)
    private int affectedAccountCount;

    /**
     * Số thứ tự lần thực hiện hành động trên cùng một announcement.
     */
    @Column(name = "sequence_no", nullable = false)
    private int sequenceNo;

    /**
     * Thời điểm bản ghi nhật ký hành động được tạo.
     */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
