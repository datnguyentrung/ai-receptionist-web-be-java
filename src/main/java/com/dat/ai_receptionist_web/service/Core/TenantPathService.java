package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.Tenant;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class TenantPathService {
    private static final Pattern PATH_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final int MAX_PATH_LENGTH = 100;
    private static final Set<String> RESERVED_PATHS = Set.of(
            "login", "auth", "context", "api", "assets", "images"
    );

    private final TenantRepository tenantRepository;
    private final TenantPathCacheService tenantPathCacheService;
    private final CacheManager cacheManager;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    public String normalizeAndValidate(String rawPath) {
        if (rawPath == null) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER, "Tenant path is required");
        }
        String normalized = rawPath.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > MAX_PATH_LENGTH || !PATH_PATTERN.matcher(normalized).matches()) {
            throw new ApiException(
                    GeneralErrorCode.INVALID_REQUEST_PARAMETER,
                    "Tenant path must be 1-100 characters of lowercase letters, numbers, and single hyphens"
            );
        }
        if (RESERVED_PATHS.contains(normalized)) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER, "Tenant path is reserved: " + normalized);
        }
        return normalized;
    }

    public TenantPathCacheService.PublicTenantDto lookupActiveByPath(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            throw new ApiException(SecurityErrorCode.TENANT_NOT_FOUND);
        }
        String normalized = rawPath.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_PATH_LENGTH
                || !PATH_PATTERN.matcher(normalized).matches()
                || RESERVED_PATHS.contains(normalized)) {
            throw new ApiException(SecurityErrorCode.TENANT_NOT_FOUND);
        }
        TenantPathCacheService.PublicTenantDto dto = tenantPathCacheService.findActiveByNormalizedPath(normalized);
        if (dto == null || dto.status() != TenantStatus.ACTIVE) {
            throw new ApiException(SecurityErrorCode.TENANT_NOT_FOUND);
        }
        return dto;
    }

    @Transactional
    public TenantPathCacheService.PublicTenantDto updateTenantPath(UUID tenantId, String rawPath) {
        String normalized = normalizeAndValidate(rawPath);
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new ApiException(SecurityErrorCode.TENANT_NOT_FOUND));

        String oldPath = tenant.getPath();
        if (!normalized.equals(oldPath) && tenantRepository.existsByPathAndTenantIdNot(normalized, tenantId)) {
            throw new ApiException(SecurityErrorCode.TENANT_ALREADY_EXISTS, "Tenant path already exists");
        }

        tenant.setPath(normalized);
        Tenant saved = tenantRepository.save(tenant);
        TenantPathCacheService.PublicTenantDto dto = new TenantPathCacheService.PublicTenantDto(
                saved.getTenantId(),
                saved.getPath(),
                saved.getName(),
                saved.getStatus()
        );
        syncCacheAfterCommit(oldPath, saved.getPath(), dto);
        return dto;
    }

    public void syncCacheAfterCommit(String oldPath, String newPath, TenantPathCacheService.PublicTenantDto dto) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpGlobalEpochAfterCommit(CacheDomain.TENANT_CFG);
            if ((oldPath != null && !oldPath.isBlank()) || (newPath != null && !newPath.isBlank())) {
                cacheInvalidator.afterCommit(() -> {
                    if (oldPath != null && !oldPath.isBlank()) {
                        tenantPathCacheService.evictNegativeCache(oldPath);
                    }
                    if (newPath != null && !newPath.isBlank()) {
                        tenantPathCacheService.evictNegativeCache(newPath);
                    }
                });
            }
            return;
        }

        Runnable task = () -> {
            try {
                Cache cache = cacheManager.getCache(TenantPathCacheService.CACHE_NAME);
                if (cache != null) {
                    if (oldPath != null && !oldPath.isBlank()) {
                        cache.evict(oldPath);
                    }
                    if (newPath != null && !newPath.isBlank()) {
                        cache.evict(newPath);
                    }
                }
                if (oldPath != null && !oldPath.isBlank()) {
                    tenantPathCacheService.evictNegativeCache(oldPath);
                }
                if (newPath != null && !newPath.isBlank()) {
                    tenantPathCacheService.evictNegativeCache(newPath);
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to sync tenantByPath cache for oldPath={}, newPath={}: {}",
                        oldPath, newPath, ex.getMessage());
            } finally {
                try {
                    Cache activeTenants = cacheManager.getCache(TenantPathCacheService.ACTIVE_TENANT_CACHE);
                    if (activeTenants != null) {
                        activeTenants.evict(TenantPathCacheService.ACTIVE_TENANT_KEY);
                    }
                } catch (RuntimeException ex) {
                    log.warn("Failed to evict active job tenants", ex);
                }
            }
        };

        TransactionAfterCommitExecutor.afterSuccessfulCommit(task);
    }
}
