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
            ORDER BY c.code ASC,
                     c.contentVersion DESC
            """)
    List<GameContentCatalog> findReleasedMissionTemplates();

    @Query("""
            SELECT c FROM GameContentCatalog c
            WHERE c.contentType = 'MISSION_TEMPLATE'
              AND c.code = :code
              AND c.contentVersion = :version
            ORDER BY c.updatedAt DESC
            """)
    List<GameContentCatalog> findMissionTemplateByCodeAndVersion(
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
            """)
    List<GameContentCatalog> findApprovedQuizPool(
            @Param("groupName") String groupName
    );

    List<GameContentCatalog> findByContentTypeAndGroupNameAndStatus(
            String contentType, String groupName, String status);

    Optional<GameContentCatalog> findByContentTypeAndId(
            String contentType, UUID id);
}
