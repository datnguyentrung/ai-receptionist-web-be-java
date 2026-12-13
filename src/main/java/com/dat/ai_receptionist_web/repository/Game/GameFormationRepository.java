package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameFormation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface GameFormationRepository extends JpaRepository<GameFormation, UUID> {
    Optional<GameFormation> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
}
