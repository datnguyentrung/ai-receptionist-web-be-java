package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameCommanderAxisScoreRepository extends JpaRepository<GameCommanderAxisScore, UUID> {
    List<GameCommanderAxisScore> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameCommanderAxisScore> findByTenantIdAndStudentIdAndAxis(UUID tenantId, UUID studentId, String axis);
}
