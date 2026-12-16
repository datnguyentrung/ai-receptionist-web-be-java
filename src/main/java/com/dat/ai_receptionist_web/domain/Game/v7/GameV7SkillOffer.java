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
@Table(name = "game_v7_skill_offer", schema = "game")
public class GameV7SkillOffer extends TenantScopedEntity {
    @Id
    @Column(name = "offer_id")
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "source_type", nullable = false)
    private String sourceType;

    @Column(name = "source_id", nullable = false)
    private String sourceId;

    @Column(name = "seed", nullable = false)
    private long seed;

    @Column(name = "choices_json", nullable = false, columnDefinition = "TEXT")
    private String choicesJson;

    @Column(name = "status", nullable = false)
    private String status = "PENDING";

    @Column(name = "selected_option_id")
    private String selectedOptionId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "resolved_at")
    private Instant resolvedAt;
}
