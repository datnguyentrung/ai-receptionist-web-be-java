package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface MarketingContentRepository extends JpaRepository<MarketingContent,UUID>, JpaSpecificationExecutor<MarketingContent> {
    Optional<MarketingContent> findByTenantIdAndMarketingContentId(UUID tenantId, UUID id);
    boolean existsByTenantIdAndMarketingSocialAccount_MarketingSocialAccountIdAndExternalPostIdAndMarketingContentIdNot(UUID tenantId,UUID accountId,String postId,UUID excludedId);
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MarketingContent c where c.tenantId=:tenantId and c.marketingContentId=:id")
    Optional<MarketingContent> lock(UUID tenantId, UUID id);

    @Query(value = "SELECT marketing_content_id FROM marketing.marketing_content WHERE tenant_id = :tenant AND next_sync_at <= :now AND status = 'PUBLISHED' ORDER BY next_sync_at LIMIT :batch FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<UUID> findDueSyncIds(@Param("tenant") UUID tenant, @Param("now") java.time.LocalDateTime now, @Param("batch") int batch);
}
