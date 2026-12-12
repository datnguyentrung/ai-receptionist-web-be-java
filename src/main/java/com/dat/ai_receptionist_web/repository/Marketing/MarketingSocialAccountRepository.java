package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingSocialAccountRepository extends JpaRepository<MarketingSocialAccount,UUID>, JpaSpecificationExecutor<MarketingSocialAccount> {
    Optional<MarketingSocialAccount> findByTenantIdAndMarketingSocialAccountId(UUID tenantId, UUID id);
    List<MarketingSocialAccount> findByTenantIdAndActiveTrueAndTokenExpiresAtIsNotNull(UUID tenantId);
}
