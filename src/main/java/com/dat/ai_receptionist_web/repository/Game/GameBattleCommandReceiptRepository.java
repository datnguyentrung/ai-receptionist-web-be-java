package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameBattleCommandReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface GameBattleCommandReceiptRepository extends JpaRepository<GameBattleCommandReceipt, UUID> {
    Optional<GameBattleCommandReceipt> findByBattleIdAndActionId(UUID battleId, UUID actionId);
}
