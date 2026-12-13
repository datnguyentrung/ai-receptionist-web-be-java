package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_owned_card", schema = "game")
public class GameOwnedCard extends TenantScopedEntity {
    @Id @Column(name = "owned_card_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "card_id", nullable = false) private String cardId;
    @Column(name = "level", nullable = false) private int level = 1;
    @Column(name = "unlocked_at", nullable = false, updatable = false) private Instant unlockedAt = Instant.now();
}
