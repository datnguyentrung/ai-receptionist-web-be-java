package com.dat.ai_receptionist_web.repository.Core;

import com.dat.ai_receptionist_web.domain.Core.TenantMembership;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface TenantMembershipRepository extends JpaRepository<TenantMembership, UUID> {
    Optional<TenantMembership> findByTenantIdAndUser_UserId(UUID tenantId, UUID userId);

    boolean existsByTenantIdAndUser_UserIdAndStatus(UUID tenantId, UUID userId, TenantMembershipStatus status);

    @Query("select distinct tm.tenantId from TenantMembership tm where tm.user.userId = :userId")
    List<UUID> findTenantIdsByUserId(@Param("userId") UUID userId);

    @Query("""
            select distinct tm.user.userId
            from TenantMembership tm
            where tm.tenantId = :tenantId
              and tm.user.userId in :userIds
              and tm.status = com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE
              and tm.user.status = com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE
            """)
    Set<UUID> findActiveUserIdsInTenant(@Param("tenantId") UUID tenantId, @Param("userIds") Set<UUID> userIds);

    @Query("""
            select tm
            from TenantMembership tm
            join fetch tm.tenant t
            where tm.user.userId = :userId
              and tm.status = :membershipStatus
              and t.status = :tenantStatus
            order by t.name asc
            """)
    List<TenantMembership> findActiveMembershipsForUser(
            @Param("userId") UUID userId,
            @Param("membershipStatus") TenantMembershipStatus membershipStatus,
            @Param("tenantStatus") TenantStatus tenantStatus
    );

    default List<TenantMembership> findActiveMembershipsForUser(UUID userId) {
        return findActiveMembershipsForUser(userId, TenantMembershipStatus.ACTIVE, TenantStatus.ACTIVE);
    }

    @Query("""
            select tm
            from TenantMembership tm
            join fetch tm.user u
            where tm.tenantId = :tenantId
              and tm.status = com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE
              and u.status = com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE
              and (:search is null or :search = ''
                   or lower(cast(u.userId as string)) like lower(concat('%', :search, '%')))
            order by u.userId asc
            """)
    org.springframework.data.domain.Page<TenantMembership> findActiveReferrersInTenant(
            @Param("tenantId") UUID tenantId,
            @Param("search") String search,
            org.springframework.data.domain.Pageable pageable
    );
}
