package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Bản ghi hoạt động game (nhiệm vụ hoặc quiz) của học viên.
 */
@Getter
@Setter
@Entity
@Table(name = "game_activity_record", schema = "game")
public class GameActivityRecord {
    /**
     * Loại hoạt động nhiệm vụ.
     */
    public static final String TYPE_MISSION = "MISSION";
    /**
     * Loại hoạt động câu hỏi trắc nghiệm (quiz).
     */
    public static final String TYPE_QUIZ = "QUIZ";

    /**
     * Mã định danh duy nhất của bản ghi hoạt động.
     */
    @Id
    @Column(name = "record_id")
    private UUID id;

    /**
     * Mã học viên thực hiện hoạt động.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Mã ngày nhiệm vụ liên kết (nếu có).
     */
    @Column(name = "mission_day_id")
    private UUID missionDayId;

    /**
     * Loại hoạt động (MISSION hoặc QUIZ).
     */
    @Column(name = "activity_type", nullable = false, length = 16)
    private String activityType;

    /**
     * Mã slot nhiệm vụ trong ngày.
     */
    @Column(name = "slot_id", length = 32)
    private String slotId;

    /**
     * Chỉ số lượt quyền lợi điểm danh được sử dụng.
     */
    @Column(name = "entitlement_index")
    private Integer entitlementIndex;

    /**
     * Mã mẫu nhiệm vụ hoặc bộ câu hỏi.
     */
    @Column(name = "template_id", length = 32)
    private String templateId;

    /**
     * Phiên bản của mẫu nội dung được áp dụng.
     */
    @Column(name = "template_version")
    private Integer templateVersion;

    /**
     * Mức độ khó của hoạt động.
     */
    @Column(name = "difficulty", length = 16)
    private String difficulty;

    /**
     * Trạng thái hiện tại của hoạt động.
     */
    @Column(name = "status", nullable = false, length = 24)
    private String status = "IN_PROGRESS";

    /**
     * Kết quả hoàn thành của hoạt động.
     */
    @Column(name = "outcome", length = 24)
    private String outcome;

    /**
     * Điểm số đạt được trong hoạt động.
     */
    @Column(name = "score", nullable = false)
    private int score = 0;

    /**
     * Cờ đánh dấu học viên đã đạt yêu cầu hay chưa.
     */
    @Column(name = "passed", nullable = false)
    private boolean passed = false;

    /**
     * Mã token giữ chỗ (lease) để chống thực hiện đồng thời.
     */
    @Column(name = "lease_token", length = 128)
    private String leaseToken;

    /**
     * Mã thiết bị đang thực hiện hoạt động.
     */
    @Column(name = "device_id", length = 128)
    private String deviceId;

    /**
     * Thời điểm hết hạn giữ chỗ (lease).
     */
    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    /**
     * Mã bằng chứng mở khóa hoạt động (nếu có).
     */
    @Column(name = "unlock_proof_id")
    private UUID unlockProofId;

    /**
     * Khóa chống trùng lặp yêu cầu (idempotency).
     */
    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    /**
     * Dữ liệu chi tiết của hoạt động dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payloadJson = "{}";

    /**
     * Phiên bản dữ liệu phục vụ kiểm soát đồng bộ.
     */
    @Column(name = "version", nullable = false)
    private int version = 1;

    /**
     * Thời điểm bắt đầu hoạt động.
     */
    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    /**
     * Thời điểm nộp kết quả hoạt động.
     */
    @Column(name = "submitted_at")
    private Instant submittedAt;

    /**
     * Thời điểm hết hạn hoàn thành hoạt động.
     */
    @Column(name = "expires_at")
    private Instant expiresAt;

    /**
     * Thời điểm kết thúc hoạt động.
     */
    @Column(name = "finished_at")
    private Instant finishedAt;
}
