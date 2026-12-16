package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlaySession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GamePlaySessionRepository extends JpaRepository<GamePlaySession, UUID> {
    Optional<GamePlaySession> findByIdAndTenantIdAndStudentIdAndSessionType(
            UUID id, UUID tenantId, UUID studentId, String sessionType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM GamePlaySession s
            WHERE s.id = :id AND s.tenantId = :tenantId AND s.studentId = :studentId AND s.sessionType = :sessionType
            """)
    Optional<GamePlaySession> findByIdAndTenantIdAndStudentIdAndSessionTypeForUpdate(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("sessionType") String sessionType);

    Optional<GamePlaySession> findByIdAndTenantIdAndStudentIdAndSessionTypeAndParentSessionId(
            UUID id, UUID tenantId, UUID studentId, String sessionType, UUID parentSessionId);

    Optional<GamePlaySession> findFirstByTenantIdAndStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
            UUID tenantId, UUID studentId, String sessionType, Collection<String> statuses);

    List<GamePlaySession> findByTenantIdAndStudentIdAndSessionTypeAndStatusIn(
            UUID tenantId, UUID studentId, String sessionType, Collection<String> statuses);
}
