package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.context.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Thực thi tác vụ nền/scheduler độc lập cho từng Tenant đang ACTIVE.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TenantJobRunner {
    private final TenantPathCacheService tenantCache;

    public void runForAllActiveTenants(String jobName, Consumer<UUID> task) {
        for (UUID tenantId : tenantCache.findActiveTenantIds()) {
            try {
                TenantContext.runWithTenant(tenantId, () -> task.accept(tenantId));
            } catch (RuntimeException exception) {
                log.error("Tenant job failed job={} tenantId={}", jobName, tenantId, exception);
            }
        }
    }
}
