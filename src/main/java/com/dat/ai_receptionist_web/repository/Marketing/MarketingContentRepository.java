package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingContentRepository extends JpaRepository<MarketingContent,UUID>, JpaSpecificationExecutor<MarketingContent> {
    Optional<MarketingContent> findByTenantIdAndMarketingContentId(UUID tenantId, UUID id);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MarketingContent c where c.tenantId=:tenantId and c.marketingContentId=:id")
    Optional<MarketingContent> lock(UUID tenantId, UUID id);
}
