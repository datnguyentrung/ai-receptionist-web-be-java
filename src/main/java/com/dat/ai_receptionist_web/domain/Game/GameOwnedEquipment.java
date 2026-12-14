package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_owned_equipment", schema = "game")
public class GameOwnedEquipment extends TenantScopedEntity {
    @Id @Column(name = "owned_equipment_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "equipment_id", nullable = false) private String equipmentId;
    @Column(name = "rarity_rank", nullable = false) private int rarityRank = 1;
    @Column(name = "level", nullable = false) private int level = 1;
    @Column(name = "equipped_slot") private String equippedSlot;
    @Column(name = "unlocked_at", nullable = false, updatable = false) private Instant unlockedAt = Instant.now();
}
