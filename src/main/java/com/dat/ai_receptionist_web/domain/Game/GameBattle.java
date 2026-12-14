package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_battle", schema = "game")
public class GameBattle extends TenantScopedEntity {
    @Id
    @Column(name = "battle_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "mode", nullable = false)
    private String mode;

    @Column(name = "target_id", nullable = false)
    private String targetId;

    @Column(name = "difficulty", nullable = false)
    private String difficulty = "STANDARD";

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "current_round", nullable = false)
    private int currentRound = 1;

    @Column(name = "state_version", nullable = false)
    private int stateVersion = 1;

    @Column(name = "last_seq", nullable = false)
    private int lastSeq = 0;

    @Column(name = "rng_seed_enc", nullable = false)
    private String rngSeedEnc;

    @Column(name = "rng_cursor", nullable = false)
    private long rngCursor = 0;

    @Column(name = "catalog_version", nullable = false)
    private String catalogVersion = "6.0.0";

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "TEXT")
    private String snapshotJson;

    @Column(name = "writer_lease_id")
    private String writerLeaseId;

    @Column(name = "st_spent", nullable = false)
    private int stSpent = 0;

    @Column(name = "reward_status", nullable = false)
    private String rewardStatus = "NONE";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
