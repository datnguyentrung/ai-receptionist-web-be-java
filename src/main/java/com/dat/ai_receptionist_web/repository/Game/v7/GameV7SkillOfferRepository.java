package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7SkillOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameV7SkillOfferRepository extends JpaRepository<GameV7SkillOffer, UUID> {
    Optional<GameV7SkillOffer> findByIdAndTenantIdAndStudentIdAndRunId(
            UUID id, UUID tenantId, UUID studentId, UUID runId);

    Optional<GameV7SkillOffer> findByRunIdAndSourceTypeAndSourceId(
            UUID runId, String sourceType, String sourceId);
}
