package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_attendance_entitlement", schema = "game")
public class GameAttendanceEntitlement extends TenantScopedEntity {
    @Id
    @Column(name = "entitlement_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "original_session_id", nullable = false)
    private UUID originalSessionId;

    @Column(name = "week_key", nullable = false)
    private String weekKey;

    @Column(name = "reward_j", nullable = false)
    private int rewardJ = 0;

    @Column(name = "reward_g", nullable = false)
    private int rewardG = 0;

    @Column(name = "status", nullable = false)
    private String status = "GRANTED";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
