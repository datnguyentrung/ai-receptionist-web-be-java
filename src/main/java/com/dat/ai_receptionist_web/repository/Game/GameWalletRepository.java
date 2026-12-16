package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameWallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface GameWalletRepository extends JpaRepository<GameWallet, UUID> {
    Optional<GameWallet> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM GameWallet w WHERE w.tenantId = :tenantId AND w.studentId = :studentId")
    Optional<GameWallet> findByTenantIdAndStudentIdForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId
    );
}
