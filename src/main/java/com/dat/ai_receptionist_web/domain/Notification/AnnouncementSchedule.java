package com.dat.ai_receptionist_web.domain.Notification;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

/** Announcement hẹn giờ. scheduledAt theo giờ địa phương Asia/Ho_Chi_Minh (nhất quán với schema notification). */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "announcement_schedule", schema = "notification")
public class AnnouncementSchedule extends TenantScopedEntity {
    public static final String SCHEDULED = "SCHEDULED";
    public static final String PROCESSING = "PROCESSING";
    public static final String SENT = "SENT";
    public static final String CANCELED = "CANCELED";
    public static final String FAILED = "FAILED";

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "announcement_schedule_id", nullable = false, updatable = false)
    private UUID announcementScheduleId;

    @Column(name = "created_by_user_id", nullable = false, updatable = false)
    private UUID createdByUserId;

    @Column(name = "created_by_person_id", updatable = false)
    private UUID createdByPersonId;

    @Column(name = "created_relationship_type", length = 30, updatable = false)
    private String createdRelationshipType;

    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;

    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "failure_reason", length = 80)
    private String failureReason;

    @Column(name = "notification_id")
    private UUID notificationId;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    /** Thời điểm thử lại sau khi hoãn do rate limit; scheduledAt gốc giữ nguyên để tính max-lateness. */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    @Column(name = "recipient_count_at_schedule")
    private Integer recipientCountAtSchedule;

    @Column(name = "recipient_set_hash", length = 64)
    private String recipientSetHash;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @Column(name = "canceled_by_user_id")
    private UUID canceledByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (status == null) status = SCHEDULED;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
