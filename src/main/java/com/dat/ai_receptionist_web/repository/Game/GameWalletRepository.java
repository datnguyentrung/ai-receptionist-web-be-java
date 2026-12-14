package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameWallet;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface GameWalletRepository extends JpaRepository<GameWallet, UUID> {
    Optional<GameWallet> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
}
