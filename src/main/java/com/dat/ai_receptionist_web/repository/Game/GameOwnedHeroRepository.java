package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameOwnedHero;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameOwnedHeroRepository extends JpaRepository<GameOwnedHero, UUID> {
    List<GameOwnedHero> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameOwnedHero> findByTenantIdAndStudentIdAndHeroId(UUID tenantId, UUID studentId, String heroId);
}
