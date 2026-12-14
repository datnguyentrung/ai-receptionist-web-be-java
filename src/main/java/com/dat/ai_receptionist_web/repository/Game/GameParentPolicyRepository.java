package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameParentPolicy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface GameParentPolicyRepository extends JpaRepository<GameParentPolicy, UUID> {
    Optional<GameParentPolicy> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
}
