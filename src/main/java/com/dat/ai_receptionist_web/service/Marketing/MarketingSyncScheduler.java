package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
@Component
@RequiredArgsConstructor
public class MarketingSyncScheduler {
    private final TenantJobRunner tenants;
    private final MarketingContentSyncService sync;
    @Scheduled(fixedDelayString="${marketing.sync.poll-delay-ms:60000}")
    public void poll() {
        tenants.runForAllActiveTenants("marketing-metrics",tenant->sync.poll());
    }
}
