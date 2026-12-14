package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_achievement_unlock", schema = "game")
public class GameAchievementUnlock extends TenantScopedEntity {
    @Id @Column(name = "unlock_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "achievement_id", nullable = false) private String achievementId;
    @Column(name = "catalog_version", nullable = false) private String catalogVersion = "6.0.0";
    @Column(name = "unlocked_at", nullable = false, updatable = false) private Instant unlockedAt = Instant.now();
}
