package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7BossAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameV7BossAttemptRepository extends JpaRepository<GameV7BossAttempt, UUID> {
    Optional<GameV7BossAttempt> findByIdAndTenantIdAndStudentIdAndRunId(
            UUID id, UUID tenantId, UUID studentId, UUID runId);
}
