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
@Table(name = "game_play_event", schema = "game")
public class GamePlayEvent extends TenantScopedEntity {
    public static final String KIND_RUN_EVENT = "RUN_EVENT";
    public static final String KIND_COMMAND_RECEIPT = "COMMAND_RECEIPT";

    @Id
    @Column(name = "event_id")
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "student_id")
    private UUID studentId;

    @Column(name = "event_kind", nullable = false, length = 24)
    private String eventKind;

    @Column(name = "seq")
    private Integer seq;

    @Column(name = "action_id")
    private UUID actionId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "accepted_version")
    private Integer acceptedVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payloadJson = "{}";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
