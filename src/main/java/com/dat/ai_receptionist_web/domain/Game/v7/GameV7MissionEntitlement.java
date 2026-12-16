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
@Table(name = "game_v7_mission_entitlement", schema = "game")
public class GameV7MissionEntitlement extends TenantScopedEntity {
    @Id
    @Column(name = "entitlement_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "daily_assignment_id", nullable = false)
    private UUID dailyAssignmentId;

    @Column(name = "slot_id", nullable = false)
    private String slotId;

    @Column(name = "entitlement_index", nullable = false)
    private int entitlementIndex;

    @Column(name = "source", nullable = false)
    private String source;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "reserved_attempt_id")
    private UUID reservedAttemptId;

    @Column(name = "consumed_attempt_id")
    private UUID consumedAttemptId;

    @Column(name = "unlock_proof_id")
    private UUID unlockProofId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
