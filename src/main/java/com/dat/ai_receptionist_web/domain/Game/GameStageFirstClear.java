package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_stage_first_clear", schema = "game")
public class GameStageFirstClear extends TenantScopedEntity {
    @Id @Column(name = "first_clear_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "stage_number", nullable = false) private int stageNumber;
    @Column(name = "best_standard_stars", nullable = false) private int bestStandardStars = 0;
    @Column(name = "cleared_at", nullable = false, updatable = false) private Instant clearedAt = Instant.now();
}
