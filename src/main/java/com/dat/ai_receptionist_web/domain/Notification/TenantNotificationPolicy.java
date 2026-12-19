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
 * Cấu hình chính sách bật/tắt và tham số thông báo theo từng tenant và mã thông báo.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "tenant_notification_policy", schema = "notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_tenant_notification_policy",
                columnNames = {"tenant_id", "notification_key"}))
public class TenantNotificationPolicy extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của cấu hình chính sách thông báo tenant.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "tenant_notification_policy_id", nullable = false, updatable = false)
    private UUID tenantNotificationPolicyId;

    /**
     * Mã định danh mẫu thông báo áp dụng chính sách.
     */
    @Column(name = "notification_key", nullable = false, length = 80)
    private String notificationKey;

    /**
     * Cờ cho biết loại thông báo này có đang được bật cho tenant hay không.
     */
    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    /**
     * Chuỗi JSON chứa các tham số tùy chỉnh của chính sách thông báo.
     */
    @Column(name = "params_json", nullable = false, columnDefinition = "text")
    @Builder.Default
    private String paramsJson = "{}";

    /**
     * Số phiên bản phục vụ kiểm soát đồng thời lạc quan (optimistic locking).
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Mã định danh tài khoản người dùng cập nhật chính sách gần nhất.
     */
    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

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
