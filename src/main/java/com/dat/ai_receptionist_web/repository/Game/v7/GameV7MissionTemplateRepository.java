package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7MissionTemplateRepository extends JpaRepository<GameV7MissionTemplate, UUID> {
    @Query("""
            SELECT t FROM GameV7MissionTemplate t
            WHERE t.released = true
              AND (t.tenantId IS NULL OR t.tenantId = :tenantId)
            ORDER BY t.templateId ASC, t.templateVersion DESC
            """)
    List<GameV7MissionTemplate> findReleasedForTenant(@Param("tenantId") UUID tenantId);

    @Query("""
            SELECT t FROM GameV7MissionTemplate t
            WHERE t.templateId = :templateId
              AND t.templateVersion = :templateVersion
              AND (t.tenantId IS NULL OR t.tenantId = :tenantId)
            ORDER BY CASE WHEN t.tenantId IS NOT NULL THEN 0 ELSE 1 END
            """)
    List<GameV7MissionTemplate> findByTemplateIdAndVersionForTenant(
            @Param("tenantId") UUID tenantId,
            @Param("templateId") String templateId,
            @Param("templateVersion") int templateVersion);

    Optional<GameV7MissionTemplate> findFirstByTemplateIdAndReleasedTrueOrderByTemplateVersionDesc(String templateId);
}
