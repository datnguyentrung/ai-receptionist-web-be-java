package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingTargetRepository extends JpaRepository<MarketingTarget,UUID>, JpaSpecificationExecutor<MarketingTarget> {
    Optional<MarketingTarget> findByTenantIdAndMarketingTargetId(UUID tenantId, UUID id);
}
