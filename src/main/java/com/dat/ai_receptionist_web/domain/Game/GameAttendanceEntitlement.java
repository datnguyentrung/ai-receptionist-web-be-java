package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Quyền lợi và phần thưởng game được cấp từ việc điểm danh buổi tập.
 */
@Getter
@Setter
@Entity
@Table(name = "game_attendance_entitlement", schema = "game")
public class GameAttendanceEntitlement {
    /**
     * Mã định danh duy nhất của quyền lợi điểm danh.
     */
    @Id
    @Column(name = "entitlement_id")
    private UUID id;

    /**
     * Mã học viên nhận quyền lợi.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Mã buổi học gốc phát sinh quyền lợi điểm danh.
     */
    @Column(name = "original_session_id", nullable = false)
    private UUID originalSessionId;

    /**
     * Khóa định danh tuần áp dụng quyền lợi.
     */
    @Column(name = "week_key", nullable = false)
    private String weekKey;

    /**
     * Số lượng tài nguyên J được thưởng.
     */
    @Column(name = "reward_j", nullable = false)
    private int rewardJ = 0;

    /**
     * Số lượng tài nguyên G được thưởng.
     */
    @Column(name = "reward_g", nullable = false)
    private int rewardG = 0;

    /**
     * Trạng thái cấp quyền lợi (ví dụ: GRANTED).
     */
    @Column(name = "status", nullable = false)
    private String status = "GRANTED";

    /**
     * Thời điểm tạo bản ghi quyền lợi.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
