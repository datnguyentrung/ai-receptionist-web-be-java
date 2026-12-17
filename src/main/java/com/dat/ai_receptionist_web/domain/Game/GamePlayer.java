package com.dat.ai_receptionist_web.domain.Game;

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
@Table(name = "game_player", schema = "game")
public class GamePlayer {
    @Id
    @Column(name = "player_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "visual_id", nullable = false, length = 16)
    private String visualId = "P01";

    @Column(name = "account_xp", nullable = false)
    private int accountXp = 0;

    @Column(name = "account_level", nullable = false)
    private int accountLevel = 1;

    @Column(name = "highest_stage_cleared", nullable = false)
    private int highestStageCleared = 0;

    @Column(name = "active_deck_id")
    private UUID activeDeckId;

    @Column(name = "active_title", length = 80)
    private String activeTitle;

    @Column(name = "active_frame_id", length = 32)
    private String activeFrameId;

    @Column(name = "leaderboard_opt_in", nullable = false)
    private boolean leaderboardOptIn = false;

    @Column(name = "tutorial_completed", nullable = false)
    private boolean tutorialCompleted = false;

    @Column(name = "active_catalog_version", nullable = false, length = 32)
    private String activeCatalogVersion = "6.0.0";

    @Column(name = "adventure_catalog_version", nullable = false, length = 32)
    private String adventureCatalogVersion = "v7.1";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unlocked_chapter_ids", nullable = false, columnDefinition = "jsonb")
    private String unlockedChapterIds = "[\"ch1_dojo\"]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "completed_chapter_ids", nullable = false, columnDefinition = "jsonb")
    private String completedChapterIds = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_ultimate_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedUltimateIds = "[\"cuon360\"]";

    @Column(name = "equipped_ultimate_id", nullable = false, length = 64)
    private String equippedUltimateId = "cuon360";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_skin_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedSkinIds = "[\"tbot_classic\"]";

    @Column(name = "active_skin_id", nullable = false, length = 64)
    private String activeSkinId = "tbot_classic";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_technique_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedTechniqueIds = "[\"tolo\",\"bande\"]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "equipped_loadout", nullable = false, columnDefinition = "jsonb")
    private String equippedLoadout = "[\"tolo\",\"bande\"]";

    @Column(name = "unlocked_loadout_slots", nullable = false)
    private int unlockedLoadoutSlots = 2;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tutorial_flags", nullable = false, columnDefinition = "jsonb")
    private String tutorialFlags = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "achievements", nullable = false, columnDefinition = "jsonb")
    private String achievements = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "difficulty_unlocks", nullable = false, columnDefinition = "jsonb")
    private String difficultyUnlocks = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "decks", nullable = false, columnDefinition = "jsonb")
    private String decks = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "formation", nullable = false, columnDefinition = "jsonb")
    private String formation = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "stage_clears", nullable = false, columnDefinition = "jsonb")
    private String stageClears = "{}";

    @Version
    @Column(name = "version", nullable = false)
    private int version = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
