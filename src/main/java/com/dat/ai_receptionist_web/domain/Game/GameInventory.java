package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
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
@Table(name = "game_inventory", schema = "game")
public class GameInventory extends TenantScopedEntity {
    public static final String TYPE_CARD = "CARD";
    public static final String TYPE_HERO = "HERO";
    public static final String TYPE_EQUIPMENT = "EQUIPMENT";

    @Id
    @Column(name = "inventory_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "item_type", nullable = false, length = 16)
    private String itemType;

    @Column(name = "item_code", nullable = false, length = 32)
    private String itemCode;

    @Column(name = "level", nullable = false)
    private int level = 1;

    @Column(name = "rarity_rank")
    private Integer rarityRank;

    @Column(name = "equipped_slot", length = 16)
    private String equippedSlot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private String metadata = "{}";

    @Column(name = "unlocked_at", nullable = false)
    private Instant unlockedAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
