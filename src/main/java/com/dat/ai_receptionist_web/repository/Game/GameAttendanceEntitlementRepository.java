package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameAttendanceEntitlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameAttendanceEntitlementRepository extends JpaRepository<GameAttendanceEntitlement, UUID> {
    Optional<GameAttendanceEntitlement> findByTenantIdAndStudentIdAndOriginalSessionId(
            UUID tenantId, UUID studentId, UUID originalSessionId);
}
