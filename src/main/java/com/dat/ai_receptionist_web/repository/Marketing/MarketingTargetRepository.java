package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface MarketingTargetRepository extends JpaRepository<MarketingTarget,UUID>, JpaSpecificationExecutor<MarketingTarget> {
    Optional<MarketingTarget> findByTenantIdAndMarketingTargetId(UUID tenantId, UUID id);

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))", nativeQuery = true)
    void acquireAdvisoryLock(@Param("lockKey") String lockKey);

    List<MarketingTarget> findByTenantId(UUID tenantId);
}
