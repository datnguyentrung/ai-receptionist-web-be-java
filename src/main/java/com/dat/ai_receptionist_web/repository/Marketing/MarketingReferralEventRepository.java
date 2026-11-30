package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingReferralEvent;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface MarketingReferralEventRepository extends JpaRepository<MarketingReferralEvent,UUID>, JpaSpecificationExecutor<MarketingReferralEvent> {
    Optional<MarketingReferralEvent> findByTenantIdAndEventKey(UUID tenantId, String eventKey);

    @Modifying
    @Query(value = "INSERT INTO marketing.marketing_referral_event(marketing_referral_event_id,tenant_id,visitor_id,visit_id,referrer_user_id,marketing_team_id,lead_id,event_type,event_key,occurred_at) VALUES(:id,:tenant,:visitor,:visit,:referrer,:team,:lead,:type,:key,CURRENT_TIMESTAMP) ON CONFLICT(tenant_id,event_key) DO NOTHING", nativeQuery = true)
    void insertIgnoreConflict(@Param("id") UUID id, @Param("tenant") UUID tenant, @Param("visitor") UUID visitor, @Param("visit") UUID visit, @Param("referrer") UUID referrer, @Param("team") UUID team, @Param("lead") UUID lead, @Param("type") String type, @Param("key") String key);
}
