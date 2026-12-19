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
    /**
     * Trạng thái đã lên lịch chờ đến giờ thực thi.
     */
    public static final String SCHEDULED = "SCHEDULED";

    /**
     * Trạng thái đang được worker xử lý phát hành.
     */
    public static final String PROCESSING = "PROCESSING";

    /**
     * Trạng thái đã phát hành thông báo thành công.
     */
    public static final String SENT = "SENT";

    /**
     * Trạng thái lịch hẹn đã bị hủy trước khi thực thi.
     */
    public static final String CANCELED = "CANCELED";

    /**
     * Trạng thái thực thi lịch hẹn thất bại.
     */
    public static final String FAILED = "FAILED";

    /**
     * Mã định danh duy nhất của lịch hẹn announcement.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "announcement_schedule_id", nullable = false, updatable = false)
    private UUID announcementScheduleId;

    /**
     * Mã định danh tài khoản người dùng tạo lịch hẹn.
     */
    @Column(name = "created_by_user_id", nullable = false, updatable = false)
    private UUID createdByUserId;

    /**
     * Mã định danh hồ sơ cá nhân của người tạo lịch hẹn (nếu có).
     */
    @Column(name = "created_by_person_id", updatable = false)
    private UUID createdByPersonId;

    /**
     * Loại quan hệ/vai trò của người tạo tại thời điểm lên lịch.
     */
    @Column(name = "created_relationship_type", length = 30, updatable = false)
    private String createdRelationshipType;

    /**
     * Khóa idempotency do client gửi lên để chống tạo trùng lịch hẹn.
     */
    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;

    /**
     * Mã băm SHA-256 nội dung yêu cầu để phát hiện xung đột dữ liệu khi replay.
     */
    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;

    /**
     * Thời điểm dự kiến phát hành announcement (theo giờ địa phương).
     */
    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt;

    /**
     * Nội dung dữ liệu cấu hình của announcement được lưu dạng JSON.
     */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payload;

    /**
     * Trạng thái hiện tại của lịch hẹn.
     */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /**
     * Mã hoặc mô tả ngắn gọn lý do thất bại nếu lịch hẹn không thực thi được.
     */
    @Column(name = "failure_reason", length = 80)
    private String failureReason;

    /**
     * Mã định danh thông báo được tạo ra sau khi lịch hẹn thực thi thành công.
     */
    @Column(name = "notification_id")
    private UUID notificationId;

    /**
     * Số lần worker đã thử thực thi lịch hẹn.
     */
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    /** Thời điểm thử lại sau khi hoãn do rate limit; scheduledAt gốc giữ nguyên để tính max-lateness. */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    /**
     * Số lượng người nhận ước tính tại thời điểm tạo lịch hẹn.
     */
    @Column(name = "recipient_count_at_schedule")
    private Integer recipientCountAtSchedule;

    /**
     * Mã băm tập hợp người nhận tại thời điểm lên lịch để kiểm tra biến động.
     */
    @Column(name = "recipient_set_hash", length = 64)
    private String recipientSetHash;

    /**
     * Mã token định danh phiên khóa xử lý (lease) của worker.
     */
    @Column(name = "lease_token")
    private UUID leaseToken;

    /**
     * Thời điểm hết hạn khóa xử lý (lease) của worker.
     */
    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    /**
     * Thời điểm lịch hẹn được thực thi hoàn tất.
     */
    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    /**
     * Thời điểm lịch hẹn bị hủy.
     */
    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    /**
     * Mã định danh tài khoản người dùng đã hủy lịch hẹn.
     */
    @Column(name = "canceled_by_user_id")
    private UUID canceledByUserId;

    /**
     * Thời điểm bản ghi lịch hẹn được tạo.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Thời điểm bản ghi lịch hẹn được cập nhật gần nhất.
     */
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
