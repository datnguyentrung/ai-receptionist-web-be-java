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
@Table(name = "notification_reminder_state", schema = "notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_notification_reminder_state",
                columnNames = {"tenant_id", "notification_key", "business_entity_id"}))
public class NotificationReminderState extends TenantScopedEntity {
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "notification_reminder_state_id", nullable = false, updatable = false)
    private UUID notificationReminderStateId;

    @Column(name = "notification_key", nullable = false, length = 80)
    private String notificationKey;

    @Column(name = "business_entity_id", nullable = false)
    private UUID businessEntityId;

    @Column(name = "last_sent_at")
    private LocalDateTime lastSentAt;

    @Column(name = "reminder_count", nullable = false)
    @Builder.Default
    private int reminderCount = 0;

    @Column(name = "next_due_at")
    private LocalDateTime nextDueAt;

    @Column(name = "stopped", nullable = false)
    @Builder.Default
    private boolean stopped = false;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
