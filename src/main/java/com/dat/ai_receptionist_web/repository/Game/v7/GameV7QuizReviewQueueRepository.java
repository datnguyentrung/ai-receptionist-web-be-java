package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizReviewQueue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7QuizReviewQueueRepository extends JpaRepository<GameV7QuizReviewQueue, UUID> {
    Optional<GameV7QuizReviewQueue> findByTenantIdAndStudentIdAndQuestionId(
            UUID tenantId, UUID studentId, UUID questionId);

    List<GameV7QuizReviewQueue> findByTenantIdAndStudentIdAndMasteredFalseOrderByLastWrongAtDesc(
            UUID tenantId, UUID studentId);
}
