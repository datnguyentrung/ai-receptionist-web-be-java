package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContentContributor;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingContentContributorRepository extends JpaRepository<MarketingContentContributor,UUID>, JpaSpecificationExecutor<MarketingContentContributor> {
    boolean existsByTenantIdAndMarketingContent_MarketingContentIdAndUser_UserId(UUID tenantId,UUID contentId,UUID userId);
}
