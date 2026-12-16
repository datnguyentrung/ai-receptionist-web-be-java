package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface GamePlayerRepository extends JpaRepository<GamePlayer, UUID> {
    Optional<GamePlayer> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM GamePlayer p WHERE p.tenantId = :tenantId AND p.studentId = :studentId")
    Optional<GamePlayer> findByTenantIdAndStudentIdForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId
    );
}
