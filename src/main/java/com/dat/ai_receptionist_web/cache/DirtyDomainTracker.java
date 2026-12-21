package com.dat.ai_receptionist_web.cache;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * In-process tracker marking cache domains as dirty when a Redis epoch bump fails.
 * Read paths immediately return {@link TenantCacheEpoch#UNAVAILABLE_EPOCH} /
 * {@link TenantCacheEpoch#UNAVAILABLE_TOKEN} until the async retry succeeds or TTL expires.
 */
@Component
public class DirtyDomainTracker {
    static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    private final ConcurrentHashMap<String, Long> dirtyUntilNanos = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final LongSupplier nanoTimeSupplier;

    public DirtyDomainTracker() {
        this(DEFAULT_TTL, System::nanoTime);
    }

    public DirtyDomainTracker(Duration ttl, LongSupplier nanoTimeSupplier) {
        Duration effective = (ttl == null || ttl.isNegative() || ttl.isZero()) ? DEFAULT_TTL : ttl;
        this.ttlNanos = effective.toNanos();
        this.nanoTimeSupplier = Objects.requireNonNull(nanoTimeSupplier, "nanoTimeSupplier must not be null");
    }

    public void markDirty(UUID tenantId, CacheDomain domain) {
        if (tenantId == null || domain == null) {
            return;
        }
        dirtyUntilNanos.put(tenantKey(tenantId, domain), nanoTimeSupplier.getAsLong() + ttlNanos);
    }

    public void markGlobalDirty(CacheDomain domain) {
        if (domain == null) {
            return;
        }
        dirtyUntilNanos.put(globalKey(domain), nanoTimeSupplier.getAsLong() + ttlNanos);
    }

    public void clear(UUID tenantId, CacheDomain domain) {
        if (tenantId == null || domain == null) {
            return;
        }
        dirtyUntilNanos.remove(tenantKey(tenantId, domain));
    }

    public void clearGlobal(CacheDomain domain) {
        if (domain == null) {
            return;
        }
        dirtyUntilNanos.remove(globalKey(domain));
    }

    public boolean isDirty(UUID tenantId, CacheDomain domain) {
        if (tenantId == null || domain == null) {
            return false;
        }
        return checkAndClean(tenantKey(tenantId, domain));
    }

    public boolean isGlobalDirty(CacheDomain domain) {
        if (domain == null) {
            return false;
        }
        return checkAndClean(globalKey(domain));
    }

    private boolean checkAndClean(String key) {
        Long expiresAt = dirtyUntilNanos.get(key);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt - nanoTimeSupplier.getAsLong() <= 0L) {
            dirtyUntilNanos.remove(key, expiresAt);
            return false;
        }
        return true;
    }

    private static String tenantKey(UUID tenantId, CacheDomain domain) {
        return "tenant:" + tenantId + ":" + domain.name();
    }

    private static String globalKey(CacheDomain domain) {
        return "global:" + domain.name();
    }
}
