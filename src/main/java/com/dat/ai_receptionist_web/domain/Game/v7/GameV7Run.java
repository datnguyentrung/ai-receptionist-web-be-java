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
@Table(name = "game_v7_run", schema = "game")
public class GameV7Run extends TenantScopedEntity {
    @Id
    @Column(name = "run_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "chapter_id", nullable = false)
    private String chapterId;

    @Column(name = "catalog_version", nullable = false)
    private String catalogVersion;

    @Column(name = "status", nullable = false)
    private String status = "CLIMBING";

    @Column(name = "scene", nullable = false)
    private String scene = "CLIMBING";

    @Column(name = "seed", nullable = false)
    private long seed;

    @Column(name = "gate_unlocked", nullable = false)
    private boolean gateUnlocked = false;

    @Column(name = "last_safe_x", nullable = false)
    private double lastSafeX = 180.0;

    @Column(name = "last_safe_y", nullable = false)
    private double lastSafeY = 0.0;

    @Column(name = "best_height", nullable = false)
    private double bestHeight = 0.0;

    @Column(name = "visited_platform_ids_json", nullable = false, columnDefinition = "TEXT")
    private String visitedPlatformIdsJson = "[]";

    @Column(name = "collected_seal_ids_json", nullable = false, columnDefinition = "TEXT")
    private String collectedSealIdsJson = "[]";

    @Column(name = "boss_loot_claimed_thresholds_json", nullable = false, columnDefinition = "TEXT")
    private String bossLootClaimedThresholdsJson = "[]";

    @Column(name = "physical_snapshot_json", nullable = false, columnDefinition = "TEXT")
    private String physicalSnapshotJson = "{}";

    @Column(name = "combat_stats_json", nullable = false, columnDefinition = "TEXT")
    private String combatStatsJson = "{}";

    @Column(name = "climbing_build_json", nullable = false, columnDefinition = "TEXT")
    private String climbingBuildJson = "{}";

    @Column(name = "active_build_json", nullable = false, columnDefinition = "TEXT")
    private String activeBuildJson = "{}";

    @Column(name = "active_boss_attempt_id")
    private UUID activeBossAttemptId;

    @Column(name = "revision", nullable = false)
    private int revision = 1;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
