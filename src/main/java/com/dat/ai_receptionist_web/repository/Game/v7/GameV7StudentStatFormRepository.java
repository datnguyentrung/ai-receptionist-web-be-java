package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentStatForm;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface GameV7StudentStatFormRepository extends JpaRepository<GameV7StudentStatForm, UUID> {
    Optional<GameV7StudentStatForm> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM GameV7StudentStatForm s WHERE s.tenantId = :tenantId AND s.studentId = :studentId")
    Optional<GameV7StudentStatForm> findForUpdateByTenantIdAndStudentId(
            @Param("tenantId") UUID tenantId, @Param("studentId") UUID studentId);
}
