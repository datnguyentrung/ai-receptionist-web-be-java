package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Chính sách kiểm soát và giới hạn game do phụ huynh thiết lập cho học viên.
 */
@Getter @Setter
@Entity
@Table(name = "game_parent_policy", schema = "game")
public class GameParentPolicy {
    /**
     * Mã định danh duy nhất của chính sách phụ huynh.
     */
    @Id
    @Column(name = "parent_policy_id")
    private UUID id;

    /**
     * Mã học viên được áp dụng chính sách.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Cờ cho phép hoặc tắt tính năng chơi game.
     */
    @Column(name = "game_enabled", nullable = false)
    private boolean gameEnabled = true;

    /**
     * Cờ xác nhận phụ huynh đã đồng ý sử dụng camera hay chưa.
     */
    @Column(name = "camera_consent_granted", nullable = false)
    private boolean cameraConsentGranted = false;

    /**
     * Phiên bản điều khoản đồng ý sử dụng camera.
     */
    @Column(name = "camera_consent_version", nullable = false)
    private int cameraConsentVersion = 0;

    /**
     * Cấu hình mức độ sử dụng camera được phép.
     */
    @Column(name = "camera_profile", nullable = false)
    private String cameraProfile = "P0";

    /**
     * Cờ cho phép học viên tham gia bảng xếp hạng hay không.
     */
    @Column(name = "leaderboard_allowed", nullable = false)
    private boolean leaderboardAllowed = false;

    /**
     * Giới hạn thời gian chơi game mỗi ngày (tính bằng giây).
     */
    @Column(name = "daily_gameplay_limit_sec", nullable = false)
    private int dailyGameplayLimitSec = 1200;

    /**
     * Giới hạn tổng thời gian sử dụng màn hình mỗi ngày (tính bằng giây).
     */
    @Column(name = "daily_screen_limit_sec", nullable = false)
    private int dailyScreenLimitSec = 1800;

    /**
     * Giờ bắt đầu khoảng thời gian yên tĩnh không được chơi.
     */
    @Column(name = "quiet_hours_start")
    private String quietHoursStart;

    /**
     * Giờ kết thúc khoảng thời gian yên tĩnh.
     */
    @Column(name = "quiet_hours_end")
    private String quietHoursEnd;

    /**
     * Mã người dùng cập nhật chính sách gần nhất.
     */
    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

    /**
     * Phiên bản phục vụ kiểm soát xung đột cập nhật (optimistic locking).
     */
    @Version
    private int version;

    /**
     * Thời điểm tạo bản ghi chính sách.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Thời điểm cập nhật chính sách gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
