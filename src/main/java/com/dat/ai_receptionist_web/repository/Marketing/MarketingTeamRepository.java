package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeam;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingTeamRepository extends JpaRepository<MarketingTeam,UUID>, JpaSpecificationExecutor<MarketingTeam> {
    Optional<MarketingTeam> findByTenantIdAndMarketingTeamId(UUID tenantId, UUID id);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from MarketingTeam t where t.tenantId=:tenantId and t.marketingTeamId=:id")
    Optional<MarketingTeam> lock(UUID tenantId, UUID id);
}
