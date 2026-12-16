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
@Table(name = "game_v7_run_event", schema = "game")
public class GameV7RunEvent extends TenantScopedEntity {
    @Id
    @Column(name = "event_id")
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "seq", nullable = false)
    private int seq;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson = "{}";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
