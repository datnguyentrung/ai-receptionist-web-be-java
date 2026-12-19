package com.dat.ai_receptionist_web.domain.Notification;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.enums.Training.NotificationPreferenceGroup;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Tùy chọn bật/tắt nhận thông báo và push theo từng nhóm thông báo của người dùng.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "user_notification_preference", schema = "notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_notification_preference",
                columnNames = {"tenant_id", "user_id", "preference_group"}))
public class UserNotificationPreference extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi tùy chọn thông báo người dùng.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "user_notification_preference_id", nullable = false, updatable = false)
    private UUID userNotificationPreferenceId;

    /**
     * Mã định danh tài khoản người dùng sở hữu cấu hình.
     */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /**
     * Nhóm thông báo áp dụng tùy chọn.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "preference_group", nullable = false, length = 60)
    private NotificationPreferenceGroup preferenceGroup;

    /**
     * Cờ cho biết người dùng có bật nhận thông báo cho nhóm này hay không.
     */
    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    /**
     * Cờ cho biết người dùng có bật nhận thông báo đẩy (push) cho nhóm này hay không.
     */
    @Column(name = "push_enabled", nullable = false)
    @Builder.Default
    private boolean pushEnabled = true;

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
