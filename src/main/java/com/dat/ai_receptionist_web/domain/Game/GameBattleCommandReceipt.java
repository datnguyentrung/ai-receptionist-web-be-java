package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_battle_command_receipt", schema = "game")
public class GameBattleCommandReceipt extends TenantScopedEntity {
    @Id @Column(name = "receipt_id") private UUID id;
    @Column(name = "battle_id", nullable = false) private UUID battleId;
    @Column(name = "action_id", nullable = false) private UUID actionId;
    @Column(name = "command_type", nullable = false) private String commandType;
    @Column(name = "accepted_version", nullable = false) private int acceptedVersion;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();
}
