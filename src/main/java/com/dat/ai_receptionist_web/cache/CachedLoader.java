package com.dat.ai_receptionist_web.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Reusable cache-aside loader encapsulating:
 * feature flag check -> epoch check (bypass on {@link TenantCacheEpoch#UNAVAILABLE_TOKEN})
 * -> cache lookup -> {@link LocalSingleFlight} -> loader -> cache put -> {@link CacheMetrics}.
 */
@Component
@Slf4j
public class CachedLoader {
    private final CacheManager cacheManager;
    private final CacheFeatureFlags featureFlags;
    private final LocalSingleFlight singleFlight;
    private final CacheMetrics cacheMetrics;

    public CachedLoader(
            @Qualifier("redisCacheManager") CacheManager cacheManager,
            CacheFeatureFlags featureFlags,
            LocalSingleFlight singleFlight,
            CacheMetrics cacheMetrics
    ) {
        this.cacheManager = cacheManager;
        this.featureFlags = featureFlags;
        this.singleFlight = singleFlight;
        this.cacheMetrics = cacheMetrics;
    }

    public <T> T load(String flag, String cacheName, String key, Supplier<T> loader, Class<T> type) {
        Objects.requireNonNull(loader, "loader must not be null");
        if (!featureFlags.isEnabled(flag) || shouldBypassKey(key)) {
            return loader.get();
        }
        return loadFromCache(cacheName, key, loader, type);
    }

    public <T> T load(
            String[] flags,
            String cacheName,
            Supplier<String> epochSupplier,
            String baseKey,
            Supplier<T> loader,
            Class<T> type
    ) {
        Objects.requireNonNull(loader, "loader must not be null");
        if (flags != null) {
            for (String flag : flags) {
                if (!featureFlags.isEnabled(flag)) {
                    return loader.get();
                }
            }
        }
        String epoch = epochSupplier == null ? null : epochSupplier.get();
        if (epoch != null && epoch.contains(TenantCacheEpoch.UNAVAILABLE_TOKEN)) {
            return loader.get();
        }
        String key = (epoch == null || epoch.isBlank()) ? baseKey : epoch + ":" + baseKey;
        if (shouldBypassKey(key)) {
            return loader.get();
        }
        return loadFromCache(cacheName, key, loader, type);
    }

    private <T> T loadFromCache(String cacheName, String key, Supplier<T> loader, Class<T> type) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            return loader.get();
        }
        T cached = tryGet(cache, cacheName, key, type);
        if (cached != null) {
            cacheMetrics.recordHit(cacheName);
            return cached;
        }
        cacheMetrics.recordMiss(cacheName);
        String flightKey = cacheName + ":" + key;
        return singleFlight.execute(flightKey, () -> {
            T doubleCheck = tryGet(cache, cacheName, key, type);
            if (doubleCheck != null) {
                return doubleCheck;
            }
            T loaded = loader.get();
            if (loaded != null) {
                tryPut(cache, cacheName, key, loaded);
            }
            return loaded;
        });
    }

    private <T> T tryGet(Cache cache, String cacheName, String key, Class<T> type) {
        try {
            return cache.get(key, type);
        } catch (RuntimeException ex) {
            cacheMetrics.recordError(cacheName, "get");
            log.warn("CachedLoader GET error cache={} key={}: {}", cacheName, key, ex.getMessage());
            return null;
        }
    }

    private void tryPut(Cache cache, String cacheName, String key, Object value) {
        try {
            cache.put(key, value);
        } catch (RuntimeException ex) {
            cacheMetrics.recordError(cacheName, "put");
            log.warn("CachedLoader PUT error cache={} key={}: {}", cacheName, key, ex.getMessage());
        }
    }

    private static boolean shouldBypassKey(String key) {
        return key != null && key.contains(TenantCacheEpoch.UNAVAILABLE_TOKEN);
    }
}
