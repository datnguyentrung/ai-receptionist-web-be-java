package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeamMember;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingTeamMemberRepository extends JpaRepository<MarketingTeamMember,UUID>, JpaSpecificationExecutor<MarketingTeamMember> {
    Optional<MarketingTeamMember> findByTenantIdAndMarketingTeamMemberId(UUID tenantId, UUID id);
    List<MarketingTeamMember> findByTenantIdAndMarketingTeam_MarketingTeamIdAndLeftAtIsNull(UUID tenantId, UUID teamId);
    boolean existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(UUID tenantId, UUID teamId,
    UUID userId);
    @Query("select m from MarketingTeamMember m join fetch m.marketingTeam t where m.tenantId=:tenantId and m.user.userId=:userId and m.leftAt is null and t.status=com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus.ACTIVE")
    List<MarketingTeamMember> referralTeams(UUID tenantId,UUID userId,org.springframework.data.domain.Pageable page);
}
