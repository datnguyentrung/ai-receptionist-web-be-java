package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Sổ cái ghi nhận lịch sử biến động ví và nhận thưởng trong game.
 */
@Getter
@Setter
@Entity
@Table(name = "game_reward_ledger", schema = "game")
public class GameRewardLedger {
    /**
     * Loại bút toán giao dịch ví tiền tệ.
     */
    public static final String ENTRY_WALLET_TX = "WALLET_TX";

    /**
     * Loại bút toán nhận thưởng.
     */
    public static final String ENTRY_REWARD_CLAIM = "REWARD_CLAIM";

    /**
     * Mã định danh duy nhất của bút toán sổ cái.
     */
    @Id
    @Column(name = "ledger_id")
    private UUID id;

    /**
     * Mã định danh học viên liên quan.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Loại bút toán ({@code WALLET_TX} hoặc {@code REWARD_CLAIM}).
     */
    @Column(name = "entry_type", nullable = false, length = 24)
    private String entryType;

    /**
     * Khóa chống trùng lặp thao tác (idempotency key).
     */
    @Column(name = "operation_key", nullable = false, length = 256)
    private String operationKey;

    /**
     * Loại tiền tệ biến động (nếu có).
     */
    @Column(name = "currency", length = 16)
    private String currency;

    /**
     * Số lượng tiền tệ thay đổi (cộng hoặc trừ).
     */
    @Column(name = "delta_amount", nullable = false)
    private int deltaAmount = 0;

    /**
     * Số dư tiền tệ sau khi thực hiện bút toán.
     */
    @Column(name = "balance_after")
    private Integer balanceAfter;

    /**
     * Lượng điểm kinh nghiệm cộng thêm.
     */
    @Column(name = "exp_amount", nullable = false)
    private int expAmount = 0;

    /**
     * Lý do phát sinh bút toán hoặc phần thưởng.
     */
    @Column(name = "reason", nullable = false, length = 64)
    private String reason;

    /**
     * Mã tham chiếu nghiệp vụ liên quan.
     */
    @Column(name = "ref_id", length = 128)
    private String refId;

    /**
     * Mã phiên chơi phát sinh bút toán (nếu có).
     */
    @Column(name = "session_id")
    private UUID sessionId;

    /**
     * Thông tin bổ sung của bút toán dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private String metadata = "{}";

    /**
     * Thời điểm ghi nhận bút toán.
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
