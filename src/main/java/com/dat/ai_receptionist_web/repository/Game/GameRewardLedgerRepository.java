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
            WHERE l.studentId = :studentId AND l.operationKey IN :keys
            """)
    List<String> findExistingOperationKeys(
            @Param("studentId") UUID studentId,
            @Param("keys") Collection<String> keys
    );
    Optional<GameRewardLedger> findByStudentIdAndOperationKey(
            UUID studentId,
            String operationKey
    );

    List<GameRewardLedger> findTop20ByStudentIdOrderByCreatedAtDesc(
            UUID studentId
    );

    List<GameRewardLedger> findTop20ByStudentIdAndEntryTypeOrderByCreatedAtDesc(
            UUID studentId,
            String entryType
    );

    @Modifying
    @Query(value = """
            INSERT INTO game.game_reward_ledger
            (ledger_id, student_id, entry_type, operation_key, currency, delta_amount, balance_after, exp_amount, reason, ref_id, session_id, metadata, created_at)
            VALUES (:id, :studentId, :entryType, :operationKey, :currency, :deltaAmount, :balanceAfter, :expAmount, :reason, :refId, :sessionId, CAST(:metadata AS jsonb), :createdAt)
            ON CONFLICT (student_id, operation_key) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(
            @Param("id") UUID id,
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
