package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameOwnedCard;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameOwnedCardRepository extends JpaRepository<GameOwnedCard, UUID> {
    List<GameOwnedCard> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameOwnedCard> findByTenantIdAndStudentIdAndCardId(UUID tenantId, UUID studentId, String cardId);
}
