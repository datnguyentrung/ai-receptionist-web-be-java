package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameContentCatalogRepository extends JpaRepository<GameContentCatalog, UUID> {

    @Query("""
            SELECT c FROM GameContentCatalog c
            WHERE c.contentType = 'MISSION_TEMPLATE'
              AND c.status = 'RELEASED'
              AND (c.tenantId IS NULL OR c.tenantId = :tenantId)
            ORDER BY c.code ASC,
                     CASE WHEN c.tenantId = :tenantId THEN 0 ELSE 1 END ASC,
                     c.contentVersion DESC
            """)
    List<GameContentCatalog> findReleasedMissionTemplatesForTenant(@Param("tenantId") UUID tenantId);

    @Query("""
            SELECT c FROM GameContentCatalog c
            WHERE c.contentType = 'MISSION_TEMPLATE'
              AND c.code = :code
              AND c.contentVersion = :version
              AND (c.tenantId IS NULL OR c.tenantId = :tenantId)
            ORDER BY CASE WHEN c.tenantId = :tenantId THEN 0 ELSE 1 END ASC
            """)
    List<GameContentCatalog> findMissionTemplateByCodeAndVersionForTenant(
            @Param("tenantId") UUID tenantId,
            @Param("code") String code,
            @Param("version") int version
    );

    Optional<GameContentCatalog> findFirstByContentTypeAndCodeAndStatusOrderByContentVersionDesc(
            String contentType, String code, String status);

    @Query("""
            SELECT c FROM GameContentCatalog c
            WHERE c.contentType = 'QUIZ_QUESTION'
              AND c.groupName = :groupName
              AND c.status = 'APPROVED'
              AND ((:groupName = 'TKD_KNOWLEDGE' AND (c.tenantId IS NULL OR c.tenantId = :tenantId))
                   OR (:groupName = 'CENTER_KNOWLEDGE' AND c.tenantId = :tenantId))
            """)
    List<GameContentCatalog> findApprovedQuizPool(
            @Param("tenantId") UUID tenantId,
            @Param("groupName") String groupName
    );

    List<GameContentCatalog> findByTenantIdAndContentTypeAndGroupNameAndStatus(
            UUID tenantId, String contentType, String groupName, String status);

    Optional<GameContentCatalog> findByTenantIdAndContentTypeAndId(
            UUID tenantId, String contentType, UUID id);
}
