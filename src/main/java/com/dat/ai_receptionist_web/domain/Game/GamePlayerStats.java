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
 * Chỉ số thuộc tính và trạng thái phong độ của người chơi.
 */
@Getter
@Setter
@Entity
@Table(name = "game_player_stats", schema = "game")
public class GamePlayerStats {
    /**
     * Mã định danh duy nhất của bản ghi chỉ số.
     */
    @Id
    @Column(name = "stat_id")
    private UUID id;

    /**
     * Mã định danh học viên tương ứng.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Điểm sức mạnh tích lũy (Strength).
     */
    @Column(name = "p_str", nullable = false)
    private double pStr = 0.0;

    /**
     * Điểm sức bền tích lũy (Endurance).
     */
    @Column(name = "p_end", nullable = false)
    private double pEnd = 0.0;

    /**
     * Điểm tốc độ tích lũy (Speed).
     */
    @Column(name = "p_spd", nullable = false)
    private double pSpd = 0.0;

    /**
     * Điểm phản xạ tích lũy (Reflex).
     */
    @Column(name = "p_ref", nullable = false)
    private double pRef = 0.0;

    /**
     * Điểm chính xác tích lũy (Accuracy).
     */
    @Column(name = "p_acc", nullable = false)
    private double pAcc = 0.0;

    /**
     * Điểm trí tuệ tích lũy (Intelligence).
     */
    @Column(name = "p_int", nullable = false)
    private double pInt = 0.0;

    /**
     * Hệ số phong độ sức mạnh hiện tại.
     */
    @Column(name = "f_str", nullable = false)
    private double fStr = 100.0;

    /**
     * Hệ số phong độ sức bền hiện tại.
     */
    @Column(name = "f_end", nullable = false)
    private double fEnd = 100.0;

    /**
     * Hệ số phong độ tốc độ hiện tại.
     */
    @Column(name = "f_spd", nullable = false)
    private double fSpd = 100.0;

    /**
     * Hệ số phong độ phản xạ hiện tại.
     */
    @Column(name = "f_ref", nullable = false)
    private double fRef = 100.0;

    /**
     * Hệ số phong độ chính xác hiện tại.
     */
    @Column(name = "f_acc", nullable = false)
    private double fAcc = 100.0;

    /**
     * Hệ số phong độ trí tuệ hiện tại.
     */
    @Column(name = "f_int", nullable = false)
    private double fInt = 100.0;

    /**
     * Ngày gần nhất đạt điều kiện duy trì sức mạnh.
     */
    @Column(name = "last_qualified_str")
    private LocalDate lastQualifiedStr;

    /**
     * Ngày gần nhất đạt điều kiện duy trì sức bền.
     */
    @Column(name = "last_qualified_end")
    private LocalDate lastQualifiedEnd;

    /**
     * Ngày gần nhất đạt điều kiện duy trì tốc độ.
     */
    @Column(name = "last_qualified_spd")
    private LocalDate lastQualifiedSpd;

    /**
     * Ngày gần nhất đạt điều kiện duy trì phản xạ.
     */
    @Column(name = "last_qualified_ref")
    private LocalDate lastQualifiedRef;

    /**
     * Ngày gần nhất đạt điều kiện duy trì chính xác.
     */
    @Column(name = "last_qualified_acc")
    private LocalDate lastQualifiedAcc;

    /**
     * Ngày gần nhất đạt điều kiện duy trì trí tuệ.
     */
    @Column(name = "last_qualified_int")
    private LocalDate lastQualifiedInt;

    /**
     * Ngày gần nhất bị suy giảm phong độ sức mạnh.
     */
    @Column(name = "last_decay_str")
    private LocalDate lastDecayStr;

    /**
     * Ngày gần nhất bị suy giảm phong độ sức bền.
     */
    @Column(name = "last_decay_end")
    private LocalDate lastDecayEnd;

    /**
     * Ngày gần nhất bị suy giảm phong độ tốc độ.
     */
    @Column(name = "last_decay_spd")
    private LocalDate lastDecaySpd;

    /**
     * Ngày gần nhất bị suy giảm phong độ phản xạ.
     */
    @Column(name = "last_decay_ref")
    private LocalDate lastDecayRef;

    /**
     * Ngày gần nhất bị suy giảm phong độ chính xác.
     */
    @Column(name = "last_decay_acc")
    private LocalDate lastDecayAcc;

    /**
     * Ngày gần nhất bị suy giảm phong độ trí tuệ.
     */
    @Column(name = "last_decay_int")
    private LocalDate lastDecayInt;

    /**
     * Tổng điểm chỉ số đã sử dụng trong ngày.
     */
    @Column(name = "daily_stat_points_used", nullable = false)
    private double dailyStatPointsUsed = 0.0;

    /**
     * Ngày nghiệp vụ tính giới hạn điểm chỉ số hằng ngày.
     */
    @Column(name = "daily_stat_business_date")
    private LocalDate dailyStatBusinessDate;

    /**
     * Điểm tổng hợp theo các trục năng lực dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "axis_scores", nullable = false, columnDefinition = "jsonb")
    private String axisScores = "{}";

    /**
     * Phiên bản bản ghi phục vụ khóa lạc quan.
     */
    @Version
    @Column(name = "version", nullable = false)
    private int version = 1;

    /**
     * Thời điểm tạo bản ghi chỉ số.
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /**
     * Thời điểm cập nhật chỉ số gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
