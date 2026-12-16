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
@Table(name = "game_v7_boss_attempt", schema = "game")
public class GameV7BossAttempt extends TenantScopedEntity {
    @Id
    @Column(name = "attempt_id")
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "chapter_id", nullable = false)
    private String chapterId;

    @Column(name = "equipped_ultimate_id", nullable = false)
    private String equippedUltimateId;

    @Column(name = "status", nullable = false)
    private String status = "IN_PROGRESS";

    @Column(name = "outcome")
    private String outcome;

    @Column(name = "clock_sec")
    private Double clockSec;

    @Column(name = "damage_done")
    private Double damageDone;

    @Column(name = "ultimate_casts_json", columnDefinition = "TEXT")
    private String ultimateCastsJson;

    @Column(name = "boss_loot_thresholds_json", columnDefinition = "TEXT")
    private String bossLootThresholdsJson;

    @Column(name = "verification_status", nullable = false)
    private String verificationStatus = "PENDING";

    @Column(name = "verification_reason")
    private String verificationReason;

    @Column(name = "reward_coins", nullable = false)
    private int rewardCoins = 0;

    @Column(name = "reward_exp", nullable = false)
    private int rewardExp = 0;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    private Instant finishedAt;
}
