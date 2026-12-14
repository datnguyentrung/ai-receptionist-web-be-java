package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameStageFirstClear;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface GameStageFirstClearRepository extends JpaRepository<GameStageFirstClear, UUID> {
    List<GameStageFirstClear> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameStageFirstClear> findByTenantIdAndStudentIdAndStageNumber(UUID tenantId, UUID studentId, int stageNumber);
}
