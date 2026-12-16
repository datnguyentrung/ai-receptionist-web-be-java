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
@Table(name = "game_quiz_attempt", schema = "game")
public class GameQuizAttempt extends TenantScopedEntity {
    @Id
    @Column(name = "quiz_attempt_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "assignment_id")
    private UUID assignmentId;

    @Column(name = "question_ids_json", nullable = false, columnDefinition = "TEXT")
    private String questionIdsJson = "[]";

    @Column(name = "correct_count", nullable = false)
    private int correctCount = 0;

    @Column(name = "passed", nullable = false)
    private boolean passed = false;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt = Instant.now();

    @Column(name = "purpose")
    private String purpose;

    @Column(name = "target_slot_id")
    private String targetSlotId;

    @Column(name = "target_entitlement_index")
    private Integer targetEntitlementIndex;

    @Column(name = "unlock_proof_id")
    private UUID unlockProofId;

    @Column(name = "mode")
    private String mode;

    @Column(name = "group_name")
    private String groupName;

    @Column(name = "question_version", nullable = false)
    private int questionVersion = 1;

    @Column(name = "status", nullable = false)
    private String status = "IN_PROGRESS";

    @Column(name = "score", nullable = false)
    private int score = 0;

    @Column(name = "total_questions", nullable = false)
    private int totalQuestions = 0;

    @Column(name = "answers_json", columnDefinition = "TEXT")
    private String answersJson;

    @Column(name = "feedback_json", columnDefinition = "TEXT")
    private String feedbackJson;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revision", nullable = false)
    private int revision = 1;
}
