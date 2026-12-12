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
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "tenant_notification_policy_id", nullable = false, updatable = false)
    private UUID tenantNotificationPolicyId;

    @Column(name = "notification_key", nullable = false, length = 80)
    private String notificationKey;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "params_json", nullable = false, columnDefinition = "text")
    @Builder.Default
    private String paramsJson = "{}";

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
