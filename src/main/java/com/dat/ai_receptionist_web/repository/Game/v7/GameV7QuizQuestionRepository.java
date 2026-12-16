package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface GameV7QuizQuestionRepository extends JpaRepository<GameV7QuizQuestion, UUID> {
    @Query("""
            SELECT q FROM GameV7QuizQuestion q
            WHERE q.approvalStatus = 'APPROVED'
              AND q.groupName = :groupName
              AND (
                (:groupName = 'TKD_KNOWLEDGE' AND (q.tenantId IS NULL OR q.tenantId = :tenantId))
                OR (:groupName = 'CENTER_KNOWLEDGE' AND q.tenantId = :tenantId)
              )
            """)
    List<GameV7QuizQuestion> findApprovedPool(
            @Param("tenantId") UUID tenantId,
            @Param("groupName") String groupName);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<GameV7QuizQuestion> findByTenantIdAndId(UUID tenantId, UUID id);

    List<GameV7QuizQuestion> findByTenantIdAndGroupNameAndApprovalStatus(
            UUID tenantId, String groupName, String approvalStatus);
}
