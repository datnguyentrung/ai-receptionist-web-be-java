package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface GameStaminaStateRepository extends JpaRepository<GameStaminaState, UUID> {
    Optional<GameStaminaState> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
}
