package com.dat.ai_receptionist_web.domain.Game.v7;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_v7_reward_claim", schema = "game")
public class GameV7RewardClaim extends TenantScopedEntity {
    @Id
    @Column(name = "claim_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "run_id")
    private UUID runId;

    @Column(name = "claim_key", nullable = false)
    private String claimKey;

    @Column(name = "reward_type", nullable = false)
    private String rewardType;

    @Column(name = "coins_amount", nullable = false)
    private int coinsAmount = 0;

    @Column(name = "exp_amount", nullable = false)
    private int expAmount = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
