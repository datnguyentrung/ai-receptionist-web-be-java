package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_profile", schema = "game")
public class GameProfile extends TenantScopedEntity {
    @Id
    @Column(name = "game_profile_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "visual_id", nullable = false)
    private String visualId = "P01";

    @Column(name = "account_xp", nullable = false)
    private int accountXp = 0;

    @Column(name = "account_level", nullable = false)
    private int accountLevel = 1;

    @Column(name = "highest_stage_cleared", nullable = false)
    private int highestStageCleared = 0;

    @Column(name = "active_deck_id")
    private UUID activeDeckId;

    @Column(name = "active_title")
    private String activeTitle;

    @Column(name = "active_frame_id")
    private String activeFrameId;

    @Column(name = "leaderboard_opt_in", nullable = false)
    private boolean leaderboardOptIn = false;

    @Column(name = "tutorial_completed", nullable = false)
    private boolean tutorialCompleted = false;

    @Column(name = "active_catalog_version", nullable = false)
    private String activeCatalogVersion = "6.0.0";

    @Version
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
