package com.dat.ai_receptionist_web.domain.Game.v7;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_v7_quiz_question", schema = "game")
public class GameV7QuizQuestion {
    @Id
    @Column(name = "question_id")
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "group_name", nullable = false)
    private String groupName;

    @Column(name = "question_type", nullable = false)
    private String questionType;

    @Column(name = "difficulty", nullable = false)
    private String difficulty;

    @Column(name = "category", nullable = false)
    private String category = "GENERAL";

    @Column(name = "question_version", nullable = false)
    private int questionVersion = 1;

    @Column(name = "prompt", nullable = false, columnDefinition = "TEXT")
    private String prompt;

    @Column(name = "options_json", nullable = false, columnDefinition = "TEXT")
    private String optionsJson = "[]";

    @Column(name = "matching_pairs_json", columnDefinition = "TEXT")
    private String matchingPairsJson;

    @Column(name = "correct_answer_json", nullable = false, columnDefinition = "TEXT")
    private String correctAnswerJson;

    @Column(name = "explanation", nullable = false, columnDefinition = "TEXT")
    private String explanation = "";

    @Column(name = "media_url")
    private String mediaUrl;

    @Column(name = "approval_status", nullable = false)
    private String approvalStatus = "PENDING_REVIEW";

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
