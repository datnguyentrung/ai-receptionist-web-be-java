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
@Table(name = "game_mission_attempt", schema = "game")
public class GameMissionAttempt extends TenantScopedEntity {
    @Id
    @Column(name = "attempt_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "assignment_id", nullable = false)
    private UUID assignmentId;

    @Column(name = "nonce", nullable = false)
    private String nonce = "";

    @Column(name = "last_seq", nullable = false)
    private int lastSeq = 0;

    @Column(name = "valid_reps", nullable = false)
    private int validReps = 0;

    @Column(name = "outcome", nullable = false)
    private String outcome = "IN_PROGRESS";

    @Column(name = "fingerprint_hmac")
    private String fingerprintHmac;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "slot_id")
    private String slotId;

    @Column(name = "entitlement_index")
    private Integer entitlementIndex;

    @Column(name = "template_id")
    private String templateId;

    @Column(name = "template_version")
    private Integer templateVersion;

    @Column(name = "difficulty")
    private String difficulty;

    @Column(name = "challenge_mode")
    private String challengeMode;

    @Column(name = "motion_id")
    private String motionId;

    @Column(name = "algorithm_version")
    private String algorithmVersion;

    @Column(name = "status", nullable = false)
    private String status = "CREATED";

    @Column(name = "quality_factor")
    private Double qualityFactor;

    @Column(name = "lease_token")
    private String leaseToken;

    @Column(name = "device_id")
    private String deviceId;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "revision", nullable = false)
    private int revision = 1;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "accounted_elapsed_ms", nullable = false)
    private long accountedElapsedMs = 0L;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "valid_count", nullable = false)
    private int validCount = 0;

    @Column(name = "miss_count", nullable = false)
    private int missCount = 0;

    @Column(name = "max_combo", nullable = false)
    private int maxCombo = 0;

    @Column(name = "events_summary_json", columnDefinition = "TEXT")
    private String eventsSummaryJson;

    @Column(name = "verification_reason")
    private String verificationReason;

    @Column(name = "reward_claim_id")
    private UUID rewardClaimId;

    @Column(name = "idempotency_key")
    private String idempotencyKey;
}
