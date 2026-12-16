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
@Table(name = "game_activity_record", schema = "game")
public class GameActivityRecord extends TenantScopedEntity {
    public static final String TYPE_MISSION = "MISSION";
    public static final String TYPE_QUIZ = "QUIZ";

    @Id
    @Column(name = "record_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "mission_day_id")
    private UUID missionDayId;

    @Column(name = "activity_type", nullable = false, length = 16)
    private String activityType;

    @Column(name = "slot_id", length = 32)
    private String slotId;

    @Column(name = "entitlement_index")
    private Integer entitlementIndex;

    @Column(name = "template_id", length = 32)
    private String templateId;

    @Column(name = "template_version")
    private Integer templateVersion;

    @Column(name = "difficulty", length = 16)
    private String difficulty;

    @Column(name = "status", nullable = false, length = 24)
    private String status = "IN_PROGRESS";

    @Column(name = "outcome", length = 24)
    private String outcome;

    @Column(name = "score", nullable = false)
    private int score = 0;

    @Column(name = "passed", nullable = false)
    private boolean passed = false;

    @Column(name = "lease_token", length = 128)
    private String leaseToken;

    @Column(name = "device_id", length = 128)
    private String deviceId;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "unlock_proof_id")
    private UUID unlockProofId;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payloadJson = "{}";

    @Column(name = "version", nullable = false)
    private int version = 1;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
