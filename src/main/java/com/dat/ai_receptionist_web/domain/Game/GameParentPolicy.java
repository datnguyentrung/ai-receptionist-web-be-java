package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_parent_policy", schema = "game")
public class GameParentPolicy extends TenantScopedEntity {
    @Id
    @Column(name = "parent_policy_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "game_enabled", nullable = false)
    private boolean gameEnabled = true;

    @Column(name = "camera_consent_granted", nullable = false)
    private boolean cameraConsentGranted = false;

    @Column(name = "camera_consent_version", nullable = false)
    private int cameraConsentVersion = 0;

    @Column(name = "camera_profile", nullable = false)
    private String cameraProfile = "P0";

    @Column(name = "leaderboard_allowed", nullable = false)
    private boolean leaderboardAllowed = false;

    @Column(name = "daily_gameplay_limit_sec", nullable = false)
    private int dailyGameplayLimitSec = 1200;

    @Column(name = "daily_screen_limit_sec", nullable = false)
    private int dailyScreenLimitSec = 1800;

    @Column(name = "quiet_hours_start")
    private String quietHoursStart;

    @Column(name = "quiet_hours_end")
    private String quietHoursEnd;

    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

    @Version
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
