package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameWalletLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface GameWalletLedgerRepository extends JpaRepository<GameWalletLedger, UUID> {
    Optional<GameWalletLedger> findByTenantIdAndStudentIdAndCurrencyAndReasonAndRefId(UUID tenantId, UUID studentId, String currency, String reason, String refId);
}
