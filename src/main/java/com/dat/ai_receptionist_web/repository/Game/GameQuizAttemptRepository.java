package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameQuizAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameQuizAttemptRepository extends JpaRepository<GameQuizAttempt, UUID> {
    Optional<GameQuizAttempt> findByIdAndTenantIdAndStudentId(UUID id, UUID tenantId, UUID studentId);

    Optional<GameQuizAttempt> findByTenantIdAndStudentIdAndIdempotencyKey(
            UUID tenantId, UUID studentId, String idempotencyKey);

    Optional<GameQuizAttempt> findByUnlockProofId(UUID unlockProofId);
}
