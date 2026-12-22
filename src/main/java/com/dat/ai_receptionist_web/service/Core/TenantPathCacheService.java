package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TenantPathCacheService {
    public static final String CACHE_NAME = "tenantByPath";
    public static final String ACTIVE_TENANT_CACHE = "activeJobTenants";
    public static final String ACTIVE_TENANT_KEY = "ids";
    public static final PublicTenantDto NOT_FOUND_SENTINEL = new PublicTenantDto(null, null, null, null);
    static final Duration NEGATIVE_CACHE_TTL = Duration.ofSeconds(60);

    private final TenantRepository tenantRepository;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;
    @Value("${app.cache.env:default}")
    private String cacheEnv = "default";
    @Value("${app.cache.schema-version:1}")
    private int schemaVersion = 1;

    @Cacheable(
            cacheNames = ACTIVE_TENANT_CACHE,
            key = "@cacheEpoch.compositeGlobalEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).TENANT_CFG) + ':ids'")
    @Transactional(readOnly = true)
    public java.util.List<UUID> findActiveTenantIds() {
        return new java.util.ArrayList<>(tenantRepository.findIdsByStatus(TenantStatus.ACTIVE));
    }

    @Cacheable(
            cacheNames = CACHE_NAME,
            key = "@cacheEpoch.compositeGlobalEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).TENANT_CFG) + ':' + #normalizedPath",
            unless = "#result == null || #result.status() == null"
    )
    @Transactional(readOnly = true)
    public PublicTenantDto findActiveByNormalizedPath(String normalizedPath) {
        if (isNegativelyCached(normalizedPath)) {
            return NOT_FOUND_SENTINEL;
        }
        return tenantRepository.findByPath(normalizedPath)
                .filter(tenant -> tenant.getStatus() == TenantStatus.ACTIVE)
                .map(tenant -> new PublicTenantDto(
                        tenant.getTenantId(),
                        tenant.getPath(),
                        tenant.getName(),
                        tenant.getStatus()
                ))
                .orElseGet(() -> {
                    markNegativeCache(normalizedPath);
                    return NOT_FOUND_SENTINEL;
                });
    }

    public void evictNegativeCache(String normalizedPath) {
        if (redisTemplate == null || normalizedPath == null || normalizedPath.isBlank() || !allowRedis()) {
            return;
        }
        try {
            redisTemplate.delete(negativeCacheKey(normalizedPath));
            recordRedisSuccess();
        } catch (Exception ex) {
            recordRedisFailure();
            log.warn("Failed to evict negative tenant path cache for path={}: {}", normalizedPath, ex.getMessage());
        }
    }

    private boolean isNegativelyCached(String normalizedPath) {
        if (redisTemplate == null || normalizedPath == null || normalizedPath.isBlank() || !allowRedis()) {
            return false;
        }
        try {
            boolean cached = Boolean.TRUE.equals(redisTemplate.hasKey(negativeCacheKey(normalizedPath)));
            recordRedisSuccess();
            return cached;
        } catch (Exception ex) {
            recordRedisFailure();
            log.warn("Failed to read negative tenant path cache for path={}: {}", normalizedPath, ex.getMessage());
            return false;
        }
    }

    private void markNegativeCache(String normalizedPath) {
        if (redisTemplate == null || normalizedPath == null || normalizedPath.isBlank() || !allowRedis()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(negativeCacheKey(normalizedPath), "1", NEGATIVE_CACHE_TTL);
            recordRedisSuccess();
        } catch (Exception ex) {
            recordRedisFailure();
            log.warn("Failed to write negative tenant path cache for path={}: {}", normalizedPath, ex.getMessage());
        }
    }

    private boolean allowRedis() {
        return circuitBreaker == null || circuitBreaker.allowRequest();
    }

    private void recordRedisSuccess() {
        if (circuitBreaker != null) {
            circuitBreaker.recordSuccess();
        }
    }

    private void recordRedisFailure() {
        if (circuitBreaker != null) {
            circuitBreaker.recordFailure();
        }
    }

    String negativeCacheKey(String normalizedPath) {
        String env = (cacheEnv == null || cacheEnv.isBlank()) ? "default" : cacheEnv;
        return env + ":v" + schemaVersion + ":g:tenant-path-missing:" + normalizedPath;
    }

    public record PublicTenantDto(
            UUID tenantId,
            String path,
            String name,
            TenantStatus status
    ) {
    }
}
