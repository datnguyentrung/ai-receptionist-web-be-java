package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Bảng trạng thái nhiệm vụ theo ngày của học viên.
 */
@Getter
@Setter
@Entity
@Table(name = "game_mission_day", schema = "game")
public class GameMissionDay {
    /**
     * Nhóm nhiệm vụ hằng ngày tiêu chuẩn.
     */
    public static final String GROUP_DAILY = "DAILY";
    /**
     * Nhóm nhiệm vụ ghi đè cho ngày nghỉ.
     */
    public static final String GROUP_REST_OVERRIDE = "REST_OVERRIDE";

    /**
     * Mã định danh duy nhất của ngày nhiệm vụ.
     */
    @Id
    @Column(name = "mission_day_id")
    private UUID id;

    /**
     * Mã học viên sở hữu ngày nhiệm vụ.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Ngày nghiệp vụ áp dụng nhiệm vụ.
     */
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;

    /**
     * Nhóm nhiệm vụ trong ngày (DAILY hoặc REST_OVERRIDE).
     */
    @Column(name = "mission_group", nullable = false, length = 24)
    private String missionGroup = GROUP_DAILY;

    /**
     * Mã mẫu nhiệm vụ chính (nếu có).
     */
    @Column(name = "template_id", length = 32)
    private String templateId;

    /**
     * Tham số cấu hình của ngày nhiệm vụ dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "params_json", nullable = false, columnDefinition = "jsonb")
    private String paramsJson = "{}";

    /**
     * Trạng thái hiện tại của ngày nhiệm vụ.
     */
    @Column(name = "status", nullable = false, length = 24)
    private String status = "AVAILABLE";

    /**
     * Số lượt làm quiz đã sử dụng trong ngày.
     */
    @Column(name = "quiz_attempts_used", nullable = false)
    private int quizAttemptsUsed = 0;

    /**
     * Số lượt thực hiện nhiệm vụ vận động đã sử dụng trong ngày.
     */
    @Column(name = "move_attempts_used", nullable = false)
    private int moveAttemptsUsed = 0;

    /**
     * Phiên bản danh mục nội dung đang áp dụng.
     */
    @Column(name = "catalog_version", nullable = false, length = 32)
    private String catalogVersion = "v7.5.2";

    /**
     * Cờ đánh dấu đã sử dụng quyền đổi nhiệm vụ trong ngày hay chưa.
     */
    @Column(name = "swap_used", nullable = false)
    private boolean swapUsed = false;

    /**
     * Số lượng nhiệm vụ tiêu chuẩn đã hoàn thành.
     */
    @Column(name = "standard_completed_count", nullable = false)
    private int standardCompletedCount = 0;

    /**
     * Danh sách các mốc thưởng đã nhận dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "milestones_claimed", nullable = false, columnDefinition = "jsonb")
    private String milestonesClaimedJson = "[]";

    /**
     * Tổng thời lượng đã sử dụng trong ngày (tính bằng giây).
     */
    @Column(name = "daily_duration_used_sec", nullable = false)
    private int dailyDurationUsedSec = 0;

    /**
     * Danh sách các slot nhiệm vụ trong ngày dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "slots", nullable = false, columnDefinition = "jsonb")
    private String slotsJson = "[]";

    /**
     * Cấu hình ghi đè cho ngày nghỉ dưới dạng JSON (nếu có).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rest_override", columnDefinition = "jsonb")
    private String restOverrideJson;

    /**
     * Phiên bản phục vụ kiểm soát xung đột cập nhật (optimistic locking).
     */
    @Version
    @Column(name = "version", nullable = false)
    private int version = 0;

    /**
     * Thời điểm tạo bản ghi ngày nhiệm vụ.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Thời điểm cập nhật bản ghi ngày nhiệm vụ gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
