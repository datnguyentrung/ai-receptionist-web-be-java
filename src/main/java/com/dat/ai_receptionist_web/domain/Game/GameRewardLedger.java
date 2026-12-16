package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_reward_ledger", schema = "game")
public class GameRewardLedger extends TenantScopedEntity {
    public static final String ENTRY_WALLET_TX = "WALLET_TX";
    public static final String ENTRY_REWARD_CLAIM = "REWARD_CLAIM";

    @Id
    @Column(name = "ledger_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "entry_type", nullable = false, length = 24)
    private String entryType;

    @Column(name = "operation_key", nullable = false, length = 256)
    private String operationKey;

    @Column(name = "currency", length = 16)
    private String currency;

    @Column(name = "delta_amount", nullable = false)
    private int deltaAmount = 0;

    @Column(name = "balance_after")
    private Integer balanceAfter;

    @Column(name = "exp_amount", nullable = false)
    private int expAmount = 0;

    @Column(name = "reason", nullable = false, length = 64)
    private String reason;

    @Column(name = "ref_id", length = 128)
    private String refId;

    @Column(name = "session_id")
    private UUID sessionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private String metadata = "{}";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
