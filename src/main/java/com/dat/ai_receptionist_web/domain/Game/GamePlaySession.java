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
@Table(name = "game_play_session", schema = "game")
public class GamePlaySession extends TenantScopedEntity {
    public static final String TYPE_RUN = "RUN";
    public static final String TYPE_BOSS_ATTEMPT = "BOSS_ATTEMPT";
    public static final String TYPE_BATTLE = "BATTLE";

    @Id
    @Column(name = "session_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "session_type", nullable = false, length = 24)
    private String sessionType;

    @Column(name = "parent_session_id")
    private UUID parentSessionId;

    @Column(name = "mode", length = 32)
    private String mode;

    @Column(name = "target_id", nullable = false, length = 64)
    private String targetId;

    @Column(name = "difficulty", length = 16)
    private String difficulty;

    @Column(name = "catalog_version", length = 32)
    private String catalogVersion;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "outcome", length = 32)
    private String outcome;

    @Column(name = "seed")
    private Long seed;

    @Column(name = "state_version", nullable = false)
    private int stateVersion = 1;

    @Column(name = "last_seq", nullable = false)
    private int lastSeq = 0;

    @Column(name = "active_child_session_id")
    private UUID activeChildSessionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "state_json", nullable = false, columnDefinition = "jsonb")
    private String stateJson = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "skill_offers", nullable = false, columnDefinition = "jsonb")
    private String skillOffersJson = "[]";

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
