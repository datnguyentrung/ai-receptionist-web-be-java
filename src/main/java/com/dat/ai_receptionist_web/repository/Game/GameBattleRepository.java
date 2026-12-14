package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameBattleRepository extends JpaRepository<GameBattle, UUID> {
    Optional<GameBattle> findByIdAndTenantIdAndStudentId(UUID id, UUID tenantId, UUID studentId);
    List<GameBattle> findByTenantIdAndStudentIdAndStatusIn(UUID tenantId, UUID studentId, List<String> statuses);
}
