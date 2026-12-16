package com.dat.ai_receptionist_web.domain.Game.v7;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_v7_coach_rest_override", schema = "game")
public class GameV7CoachRestOverride extends TenantScopedEntity {
    @Id
    @Column(name = "override_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "rest_date", nullable = false)
    private LocalDate restDate;

    @Column(name = "reason_type", nullable = false)
    private String reasonType = "REST";

    @Column(name = "note")
    private String note;

    @Column(name = "approved_by_user_id", nullable = false)
    private UUID approvedByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
