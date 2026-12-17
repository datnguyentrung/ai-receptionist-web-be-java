package com.dat.ai_receptionist_web.repository.Security;

import com.dat.ai_receptionist_web.domain.Security.AuthSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {
    Optional<AuthSession> findByRefreshTokenHash(String refreshTokenHash);

    @Query(value = """
            select s
            from AuthSession s
            join fetch s.user
            left join fetch s.activeUserPerson activeUserPerson
            left join fetch activeUserPerson.user
            left join fetch activeUserPerson.person
            """,
            countQuery = """
            select count(s)
            from AuthSession s
            """)
    Page<AuthSession> findAllDetailed(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s join fetch s.user left join fetch s.activeUserPerson where s.refreshTokenHash = :hash")
    Optional<AuthSession> findByRefreshTokenHashForUpdate(@Param("hash") String hash);

    @EntityGraph(attributePaths = "activeUserPerson")
    List<AuthSession> findAllByUser_UserId(UUID userId);
    List<AuthSession> findAllByUser_UserIdAndRevokedFalse(UUID userId);

    @Query("select distinct s.fcmToken from AuthSession s where s.user.userId = :userId "
            + "and s.revoked = false and s.expiresAt > :now and s.fcmToken is not null")
    Set<String> findActiveFcmTokensByUserId(@Param("userId") UUID userId,
                                          @Param("now") LocalDateTime now);
    List<AuthSession> findAllByActiveUserPerson_Person_PersonIdAndRevokedFalse(UUID personId);
    Optional<AuthSession> findByFcmToken(String fcmToken);

    @Query("select s.user.userId, s.fcmToken from AuthSession s where s.user.userId in :userIds "
            + "and s.revoked = false and s.expiresAt > :now and s.fcmToken is not null")
    List<Object[]> findActiveFcmTokenRows(@Param("userIds") java.util.Collection<UUID> userIds,
                                          @Param("now") LocalDateTime now);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AuthSession s set s.fcmToken = null where s.fcmToken in :tokens")
    int clearFcmTokens(@Param("tokens") java.util.Collection<String> tokens);

    long countByUser_UserId(UUID userId);

    boolean existsByUser_UserIdAndDeviceFingerprint(UUID userId, String deviceFingerprint);

    @Query(value = """
            SELECT s.revoked AS revoked,
                   s.expires_at AS expiresAt,
                   s.tenant_id AS tenantId,
                   t.status AS tenantStatus,
                   tm.status AS membershipStatus,
                   s.active_user_person_id AS activeUserPersonId,
                   up.person_id AS activePersonId,
                   up.relationship_type AS activeRelationshipType,
                   CASE
                       WHEN s.active_user_person_id IS NULL THEN TRUE
                       WHEN up.active = TRUE AND up.user_id = s.user_id AND up.tenant_id = s.tenant_id THEN TRUE
                       ELSE FALSE
                   END AS activeUserPersonActive,
                   u.user_status AS userStatus,
                   u.authorization_version AS authorizationVersion,
                   r.role_id AS roleCode,
                   r.permission_version AS permissionVersion
            FROM security.auth_session s
            JOIN security.users u ON u.user_id = s.user_id
            LEFT JOIN core.tenant t ON t.tenant_id = s.tenant_id
            LEFT JOIN core.tenant_membership tm ON tm.tenant_id = s.tenant_id AND tm.user_id = s.user_id
            LEFT JOIN core.user_person up ON up.user_person_id = s.active_user_person_id
            LEFT JOIN security.user_role ur ON ur.tenant_id = s.tenant_id AND ur.user_id = u.user_id
            LEFT JOIN security.role r ON r.tenant_id = ur.tenant_id AND r.role_id = ur.role_id
            WHERE s.auth_session_id = :sessionId
              AND s.user_id = :userId
            ORDER BY r.role_id
            """, nativeQuery = true)
    List<AccessStateRow> findAccessState(@Param("sessionId") UUID sessionId, @Param("userId") UUID userId);

    interface AccessStateRow {
        boolean getRevoked();
        LocalDateTime getExpiresAt();
        UUID getTenantId();
        String getTenantStatus();
        String getMembershipStatus();
        UUID getActiveUserPersonId();
        UUID getActivePersonId();
        String getActiveRelationshipType();
        boolean getActiveUserPersonActive();
        String getUserStatus();
        long getAuthorizationVersion();
        String getRoleCode();
        Long getPermissionVersion();
    }
}
