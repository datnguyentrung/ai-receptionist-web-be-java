package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameWalletLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface GameWalletLedgerRepository extends JpaRepository<GameWalletLedger, UUID> {
    Optional<GameWalletLedger> findByTenantIdAndStudentIdAndCurrencyAndReasonAndRefId(UUID tenantId, UUID studentId, String currency, String reason, String refId);

    @Modifying
    @Query(value = """
            INSERT INTO game.game_wallet_ledger (
                ledger_id, tenant_id, student_id, currency, delta_amount, balance_after, reason, ref_id, metadata_json, created_at
            ) VALUES (
                :ledgerId, :tenantId, :studentId, :currency, :deltaAmount, :balanceAfter, :reason, :refId, :metadataJson, :createdAt
            )
            ON CONFLICT (tenant_id, student_id, currency, reason, ref_id) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(
            @Param("ledgerId") UUID ledgerId,
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("currency") String currency,
            @Param("deltaAmount") int deltaAmount,
            @Param("balanceAfter") int balanceAfter,
            @Param("reason") String reason,
            @Param("refId") String refId,
            @Param("metadataJson") String metadataJson,
            @Param("createdAt") Instant createdAt
    );
}
