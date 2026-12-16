package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7RewardClaim;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7RewardClaimRepository extends JpaRepository<GameV7RewardClaim, UUID> {
    Optional<GameV7RewardClaim> findByTenantIdAndStudentIdAndClaimKey(
            UUID tenantId, UUID studentId, String claimKey);

    List<GameV7RewardClaim> findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(
            UUID tenantId, UUID studentId);

    @Modifying
    @Query(value = """
            INSERT INTO game.game_v7_reward_claim (
                claim_id, tenant_id, student_id, run_id, claim_key, reward_type, coins_amount, exp_amount, created_at
            ) VALUES (
                :claimId, :tenantId, :studentId, :runId, :claimKey, :rewardType, :coinsAmount, :expAmount, :createdAt
            )
            ON CONFLICT (tenant_id, student_id, claim_key) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(
            @Param("claimId") UUID claimId,
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("runId") UUID runId,
            @Param("claimKey") String claimKey,
            @Param("rewardType") String rewardType,
            @Param("coinsAmount") int coinsAmount,
            @Param("expAmount") int expAmount,
            @Param("createdAt") Instant createdAt
    );
}
