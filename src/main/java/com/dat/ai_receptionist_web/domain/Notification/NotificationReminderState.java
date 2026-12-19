package com.dat.ai_receptionist_web.domain.Notification;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Trạng thái theo dõi việc gửi nhắc lại định kỳ cho một thực thể nghiệp vụ theo khóa thông báo.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "notification_reminder_state", schema = "notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_notification_reminder_state",
                columnNames = {"tenant_id", "notification_key", "business_entity_id"}))
public class NotificationReminderState extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của trạng thái nhắc lại thông báo.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "notification_reminder_state_id", nullable = false, updatable = false)
    private UUID notificationReminderStateId;

    /**
     * Mã định danh mẫu thông báo cần gửi nhắc lại.
     */
    @Column(name = "notification_key", nullable = false, length = 80)
    private String notificationKey;

    /**
     * Mã định danh của thực thể nghiệp vụ gắn với chu kỳ nhắc lại.
     */
    @Column(name = "business_entity_id", nullable = false)
    private UUID businessEntityId;

    /**
     * Thời điểm gửi thông báo nhắc lại gần nhất.
     */
    @Column(name = "last_sent_at")
    private LocalDateTime lastSentAt;

    /**
     * Tổng số lần đã gửi nhắc lại.
     */
    @Column(name = "reminder_count", nullable = false)
    @Builder.Default
    private int reminderCount = 0;

    /**
     * Thời điểm dự kiến gửi lần nhắc lại tiếp theo.
     */
    @Column(name = "next_due_at")
    private LocalDateTime nextDueAt;

    /**
     * Cờ đánh dấu đã dừng chuỗi nhắc lại hay chưa.
     */
    @Column(name = "stopped", nullable = false)
    @Builder.Default
    private boolean stopped = false;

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
