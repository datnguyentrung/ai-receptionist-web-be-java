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
@Table(name = "game_v7_quiz_review_queue", schema = "game")
public class GameV7QuizReviewQueue extends TenantScopedEntity {
    @Id
    @Column(name = "review_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "question_id", nullable = false)
    private UUID questionId;

    @Column(name = "quiz_attempt_id")
    private UUID quizAttemptId;

    @Column(name = "wrong_count", nullable = false)
    private int wrongCount = 1;

    @Column(name = "mastered", nullable = false)
    private boolean mastered = false;

    @Column(name = "last_wrong_at", nullable = false)
    private Instant lastWrongAt = Instant.now();

    @Column(name = "next_review_at")
    private Instant nextReviewAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
