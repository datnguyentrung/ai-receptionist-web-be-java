package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameQuizReviewQueue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameQuizReviewQueueRepository extends JpaRepository<GameQuizReviewQueue, UUID> {
    Optional<GameQuizReviewQueue> findByTenantIdAndStudentIdAndQuestionId(
            UUID tenantId, UUID studentId, UUID questionId);

    List<GameQuizReviewQueue> findByTenantIdAndStudentIdAndMasteredFalseOrderByLastWrongAtDesc(
            UUID tenantId, UUID studentId);
}
