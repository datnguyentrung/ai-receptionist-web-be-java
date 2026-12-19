package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Ví tài nguyên và thể lực trong game của học viên.
 */
@Getter
@Setter
@Entity
@Table(name = "game_wallet", schema = "game")
public class GameWallet {
    /**
     * Mã định danh duy nhất của ví.
     */
    @Id
    @Column(name = "wallet_id")
    private UUID id;

    /**
     * Mã định danh học viên sở hữu ví.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Số dư vàng (G).
     */
    @Column(name = "gold_g", nullable = false)
    private int goldG = 500;

    /**
     * Số dư kim cương.
     */
    @Column(name = "diamonds", nullable = false)
    private int diamonds = 0;

    /**
     * Số dư điểm chuyên cần (J).
     */
    @Column(name = "attendance_j", nullable = false)
    private int attendanceJ = 0;

    /**
     * Số lượng mảnh thẻ hiện có.
     */
    @Column(name = "card_fragments", nullable = false)
    private int cardFragments = 0;

    /**
     * Khoản nợ vàng (G) cần khấu trừ.
     */
    @Column(name = "debt_g", nullable = false)
    private int debtG = 0;

    /**
     * Khoản nợ điểm chuyên cần (J) cần khấu trừ.
     */
    @Column(name = "debt_j", nullable = false)
    private int debtJ = 0;

    /**
     * Lượng thể lực được lưu tại thời điểm neo.
     */
    @Column(name = "saved_stamina", nullable = false)
    private int savedStamina = 100;

    /**
     * Mốc thời gian (epoch giây) dùng để tính hồi thể lực.
     */
    @Column(name = "anchor_epoch_sec", nullable = false)
    private long anchorEpochSec = Instant.now().getEpochSecond();

    /**
     * Ngày gần nhất sử dụng bình hồi thể lực.
     */
    @Column(name = "daily_potion_date")
    private LocalDate dailyPotionDate;

    /**
     * Số bình hồi thể lực đã dùng trong ngày.
     */
    @Column(name = "daily_potion_count", nullable = false)
    private int dailyPotionCount = 0;

    /**
     * Phiên bản bản ghi phục vụ khóa lạc quan.
     */
    @Version
    @Column(name = "version", nullable = false)
    private int version;

    /**
     * Thời điểm cập nhật ví gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
