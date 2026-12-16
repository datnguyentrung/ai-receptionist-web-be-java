package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameMissionAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameMissionAttemptRepository extends JpaRepository<GameMissionAttempt, UUID> {
    Optional<GameMissionAttempt> findByTenantIdAndStudentIdAndIdempotencyKey(
            UUID tenantId, UUID studentId, String idempotencyKey);

    Optional<GameMissionAttempt> findByIdAndTenantIdAndStudentId(
            UUID id, UUID tenantId, UUID studentId);

    List<GameMissionAttempt> findByTenantIdAndStudentIdAndStatusIn(
            UUID tenantId, UUID studentId, Collection<String> statuses);

    List<GameMissionAttempt> findByTenantIdAndStudentIdAndAssignmentIdAndSlotId(
            UUID tenantId, UUID studentId, UUID assignmentId, String slotId);
}
