package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_formation", schema = "game")
public class GameFormation extends TenantScopedEntity {
    @Id @Column(name = "formation_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "slots_json", nullable = false, columnDefinition = "TEXT") private String slotsJson;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();
}
