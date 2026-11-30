package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingReferralEvent;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingReferralEventRepository extends JpaRepository<MarketingReferralEvent,UUID>, JpaSpecificationExecutor<MarketingReferralEvent> {
    Optional<MarketingReferralEvent> findByTenantIdAndEventKey(UUID tenantId, String eventKey);
}
