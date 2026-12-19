package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Hàng đợi ôn tập các câu hỏi trắc nghiệm học viên đã trả lời sai.
 */
@Getter
@Setter
@Entity
@Table(name = "game_quiz_review_queue", schema = "game")
public class GameQuizReviewQueue {
    /**
     * Mã định danh duy nhất của mục ôn tập.
     */
    @Id
    @Column(name = "review_id")
    private UUID id;

    /**
     * Mã định danh học viên cần ôn tập.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Mã định danh câu hỏi cần ôn lại.
     */
    @Column(name = "question_id", nullable = false)
    private UUID questionId;

    /**
     * Mã lượt làm bài gần nhất phát sinh câu sai.
     */
    @Column(name = "quiz_attempt_id")
    private UUID quizAttemptId;

    /**
     * Số lần trả lời sai câu hỏi này.
     */
    @Column(name = "wrong_count", nullable = false)
    private int wrongCount = 1;

    /**
     * Cờ đánh dấu học viên đã nắm vững câu hỏi.
     */
    @Column(name = "mastered", nullable = false)
    private boolean mastered = false;

    /**
     * Thời điểm trả lời sai gần nhất.
     */
    @Column(name = "last_wrong_at", nullable = false)
    private Instant lastWrongAt = Instant.now();

    /**
     * Thời điểm dự kiến ôn tập tiếp theo.
     */
    @Column(name = "next_review_at")
    private Instant nextReviewAt;

    /**
     * Thời điểm tạo mục trong hàng đợi ôn tập.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
