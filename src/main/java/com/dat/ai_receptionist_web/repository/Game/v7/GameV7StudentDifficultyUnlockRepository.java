package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentDifficultyUnlock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7StudentDifficultyUnlockRepository extends JpaRepository<GameV7StudentDifficultyUnlock, UUID> {
    List<GameV7StudentDifficultyUnlock> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    Optional<GameV7StudentDifficultyUnlock> findByTenantIdAndStudentIdAndTemplateId(
            UUID tenantId, UUID studentId, String templateId);
}
