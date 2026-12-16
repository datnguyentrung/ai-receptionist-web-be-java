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
@Table(name = "game_v7_student_difficulty_unlock", schema = "game")
public class GameV7StudentDifficultyUnlock extends TenantScopedEntity {
    @Id
    @Column(name = "unlock_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "template_id", nullable = false)
    private String templateId;

    @Column(name = "unlocked_difficulty_max", nullable = false)
    private String unlockedDifficultyMax = "EASY";

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
