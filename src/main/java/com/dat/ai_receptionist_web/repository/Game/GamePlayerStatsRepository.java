package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayerStats;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface GamePlayerStatsRepository extends JpaRepository<GamePlayerStats, UUID> {
    Optional<GamePlayerStats> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM GamePlayerStats s WHERE s.tenantId = :tenantId AND s.studentId = :studentId")
    Optional<GamePlayerStats> findByTenantIdAndStudentIdForUpdate(
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId
    );
}
