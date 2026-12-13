package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_wallet_ledger", schema = "game")
public class GameWalletLedger extends TenantScopedEntity {
    @Id
    @Column(name = "ledger_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "currency", nullable = false)
    private String currency;

    @Column(name = "delta_amount", nullable = false)
    private int deltaAmount;

    @Column(name = "balance_after", nullable = false)
    private int balanceAfter;

    @Column(name = "reason", nullable = false)
    private String reason;

    @Column(name = "ref_id", nullable = false)
    private String refId;

    @Column(name = "metadata_json")
    private String metadataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
