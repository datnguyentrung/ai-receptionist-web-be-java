package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7Run;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface GameV7RunRepository extends JpaRepository<GameV7Run, UUID> {
    Optional<GameV7Run> findByIdAndTenantIdAndStudentId(UUID id, UUID tenantId, UUID studentId);

    Optional<GameV7Run> findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(
            UUID tenantId, UUID studentId, Collection<String> statuses);
}
