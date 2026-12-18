package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TenantPathCacheService {
    public static final String CACHE_NAME = "tenantByPath";

    public static final String ACTIVE_TENANT_CACHE = "activeJobTenants";
    public static final String ACTIVE_TENANT_KEY = "ids";

    private final TenantRepository tenantRepository;

    @Cacheable(cacheNames = ACTIVE_TENANT_CACHE, key = "'ids'")
    @Transactional(readOnly = true)
    public java.util.List<UUID> findActiveTenantIds() {
        return new java.util.ArrayList<>(tenantRepository.findIdsByStatus(TenantStatus.ACTIVE));
    }

    @Cacheable(
            cacheNames = CACHE_NAME,
            key = "#normalizedPath",
            unless = "#result == null"
    )
    @Transactional(readOnly = true)
    public PublicTenantDto findActiveByNormalizedPath(String normalizedPath) {
        return tenantRepository.findByPath(normalizedPath)
                .filter(tenant -> tenant.getStatus() == TenantStatus.ACTIVE)
                .map(tenant -> new PublicTenantDto(
                        tenant.getTenantId(),
                        tenant.getPath(),
                        tenant.getName(),
                        tenant.getStatus()
                ))
                .orElse(null);
    }

    public record PublicTenantDto(
            UUID tenantId,
            String path,
            String name,
            TenantStatus status
    ) {
    }
}
