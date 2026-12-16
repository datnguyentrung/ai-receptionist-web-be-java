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
@Table(name = "game_v7_profile", schema = "game")
public class GameV7Profile extends TenantScopedEntity {
    @Id
    @Column(name = "v7_profile_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "catalog_version", nullable = false)
    private String catalogVersion = "v7.1";

    @Column(name = "unlocked_chapter_ids_json", nullable = false, columnDefinition = "TEXT")
    private String unlockedChapterIdsJson = "[\"ch1_dojo\"]";

    @Column(name = "completed_chapter_ids_json", nullable = false, columnDefinition = "TEXT")
    private String completedChapterIdsJson = "[]";

    @Column(name = "owned_ultimate_ids_json", nullable = false, columnDefinition = "TEXT")
    private String ownedUltimateIdsJson = "[\"cuon360\"]";

    @Column(name = "equipped_ultimate_id", nullable = false)
    private String equippedUltimateId = "cuon360";

    @Column(name = "owned_skin_ids_json", nullable = false, columnDefinition = "TEXT")
    private String ownedSkinIdsJson = "[\"tbot_classic\"]";

    @Column(name = "active_skin_id", nullable = false)
    private String activeSkinId = "tbot_classic";

    @Column(name = "tutorial_flags_json", nullable = false, columnDefinition = "TEXT")
    private String tutorialFlagsJson = "{}";

    @Column(name = "revision", nullable = false)
    private int revision = 1;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
