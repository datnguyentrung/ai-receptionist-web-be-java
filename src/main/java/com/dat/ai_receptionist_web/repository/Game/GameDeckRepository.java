package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameDeckRepository extends JpaRepository<GameDeck, UUID> {
    List<GameDeck> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameDeck> findByTenantIdAndStudentIdAndPresetIndex(UUID tenantId, UUID studentId, int presetIndex);
}
