package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameRewardLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameRewardLedgerRepository extends JpaRepository<GameRewardLedger, UUID> {
    @Query("""
            SELECT l.operationKey FROM GameRewardLedger l
            WHERE l.tenantId = :tenantId AND l.studentId = :studentId AND l.operationKey IN :keys
            """)
    List<String> findExistingOperationKeys(
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("keys") Collection<String> keys
    );
    Optional<GameRewardLedger> findByTenantIdAndStudentIdAndOperationKey(
            UUID tenantId,
            UUID studentId,
            String operationKey
    );

    List<GameRewardLedger> findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(
            UUID tenantId,
            UUID studentId
    );

    List<GameRewardLedger> findTop20ByTenantIdAndStudentIdAndEntryTypeOrderByCreatedAtDesc(
            UUID tenantId,
            UUID studentId,
            String entryType
    );

    @Modifying
    @Query(value = """
            INSERT INTO game.game_reward_ledger
            (ledger_id, tenant_id, student_id, entry_type, operation_key, currency, delta_amount, balance_after, exp_amount, reason, ref_id, session_id, metadata, created_at)
            VALUES (:id, :tenantId, :studentId, :entryType, :operationKey, :currency, :deltaAmount, :balanceAfter, :expAmount, :reason, :refId, :sessionId, CAST(:metadata AS jsonb), :createdAt)
            ON CONFLICT (tenant_id, student_id, operation_key) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("entryType") String entryType,
            @Param("operationKey") String operationKey,
            @Param("currency") String currency,
            @Param("deltaAmount") int deltaAmount,
            @Param("balanceAfter") Integer balanceAfter,
            @Param("expAmount") int expAmount,
            @Param("reason") String reason,
            @Param("refId") String refId,
            @Param("sessionId") UUID sessionId,
            @Param("metadata") String metadata,
            @Param("createdAt") Instant createdAt
    );
}
