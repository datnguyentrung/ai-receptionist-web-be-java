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
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "announcement_action_log_id", nullable = false, updatable = false)
    private UUID announcementActionLogId;

    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    @Column(name = "action", nullable = false, length = 30, updatable = false)
    private String action;

    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "affected_account_count", nullable = false)
    private int affectedAccountCount;

    @Column(name = "sequence_no", nullable = false)
    private int sequenceNo;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
