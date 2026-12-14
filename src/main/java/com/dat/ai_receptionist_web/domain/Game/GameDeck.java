package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_deck", schema = "game")
public class GameDeck extends TenantScopedEntity {
    @Id @Column(name = "deck_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "preset_index", nullable = false) private int presetIndex;
    @Column(name = "name", nullable = false) private String name;
    @Column(name = "card_ids_json", nullable = false, columnDefinition = "TEXT") private String cardIdsJson;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();
}
