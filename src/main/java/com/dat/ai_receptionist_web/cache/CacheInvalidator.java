package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Single entry point for after-commit cache invalidation.
 * <p>
 * Durability model: the database is the source of truth, Redis is the fast path.
 * <ul>
 *   <li>After the transaction commits, the epoch is bumped in Redis synchronously.</li>
 *   <li>If that bump fails, a cache-invalidation event is inserted into the projection outbox
 *       (dedicated transaction) and the projection worker bumps the epoch later.</li>
 *   <li>Critical security/config/access domains ({@code RBAC}, {@code PERMISSION}, {@code TENANT_CFG},
 *       {@code ENROLLMENT}, {@code STAFF}) insert the
 *       outbox event inside the business transaction itself (transactional outbox, fail-closed), so a JVM
 *       crash between commit and {@code afterCommit} cannot lose the invalidation. The worker's re-bump
 *       is idempotent with the fast path.</li>
 * </ul>
 * No invalidation state is kept in JVM memory except the best-effort {@link DirtyDomainTracker}.
 */
@Component
@Slf4j
public class CacheInvalidator {
    private static final Set<CacheDomain> CRITICAL_DOMAINS = EnumSet.of(
            CacheDomain.RBAC,
            CacheDomain.PERMISSION,
            CacheDomain.TENANT_CFG,
            CacheDomain.ENROLLMENT,
            CacheDomain.STAFF
    );
    private final CacheManager cacheManager;
    private final TenantCacheEpoch cacheEpoch;
    private final CacheMetrics cacheMetrics;
    private final ObjectProvider<ProjectionOutboxService> outboxServiceProvider;

    @Autowired(required = false)
    private DirtyDomainTracker dirtyDomainTracker;

    @Autowired
    public CacheInvalidator(
            @Qualifier("redisCacheManager") CacheManager cacheManager,
            TenantCacheEpoch cacheEpoch,
            CacheMetrics cacheMetrics,
            ObjectProvider<ProjectionOutboxService> outboxServiceProvider
    ) {
        this.cacheManager = cacheManager;
        this.cacheEpoch = cacheEpoch;
        this.cacheMetrics = cacheMetrics;
        this.outboxServiceProvider = outboxServiceProvider;
    }

    public void setDirtyDomainTracker(DirtyDomainTracker dirtyDomainTracker) {
        this.dirtyDomainTracker = dirtyDomainTracker;
    }

    public void afterCommit(Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        TransactionAfterCommitExecutor.afterSuccessfulCommit(action);
    }

    public void afterCommit(String dedupKey, Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        TransactionAfterCommitExecutor.afterSuccessfulCommit(dedupKey, action);
    }

    public void evictKeyAfterCommit(String cacheName, Object key) {
        Objects.requireNonNull(cacheName, "cacheName must not be null");
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        String dedupKey = "cache:evictKey:" + cacheName + ":" + key;
        afterCommit(dedupKey, () -> runWithCapturedTenant(capturedTenantId, () -> {
            try {
                Cache cache = cacheManager.getCache(cacheName);
                if (cache != null) {
                    cache.evict(key);
                }
                cacheMetrics.recordInvalidateSuccess(cacheName);
            } catch (RuntimeException ex) {
                log.error("Failed to evict cache={} key={}: {}", cacheName, key, ex.getMessage());
                cacheMetrics.recordInvalidateFailure(cacheName);
            }
        }));
    }

    public void evictCacheAfterCommit(String cacheName) {
        Objects.requireNonNull(cacheName, "cacheName must not be null");
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        String dedupKey = "cache:evictCache:" + cacheName;
        afterCommit(dedupKey, () -> runWithCapturedTenant(capturedTenantId, () -> {
            try {
                Cache cache = cacheManager.getCache(cacheName);
                if (cache != null) {
                    cache.clear();
                }
                cacheMetrics.recordInvalidateSuccess(cacheName);
            } catch (RuntimeException ex) {
                log.error("Failed to clear cache={}: {}", cacheName, ex.getMessage());
                cacheMetrics.recordInvalidateFailure(cacheName);
            }
        }));
    }

    /**
     * Bumps cache epochs for the current tenant in {@link TenantContext} after transaction commit.
     * Prefer {@link #bumpEpochAfterCommit(UUID, CacheDomain...)} in background jobs or code paths
     * where {@link TenantContext} may not be populated.
     */
    public void bumpCurrentTenantEpochAfterCommit(CacheDomain... domains) {
        UUID tenantId = TenantContext.getTenantIdOrNull();
        if (tenantId == null) {
            log.error("Missing tenant context when bumping cache epochs for domains={}; skipping invalidation",
                    (Object) domains);
            cacheMetrics.recordInvalidateFailure("missing_tenant");
            return;
        }
        bumpEpochAfterCommit(tenantId, domains);
    }

    public void bumpEpochAfterCommit(UUID tenantId, CacheDomain... domains) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (domains == null || domains.length == 0) {
            return;
        }
        for (CacheDomain domain : domains) {
            if (domain == null) {
                continue;
            }
            String dedupKey = "cache:bumpEpoch:" + tenantId + ":" + domain.name();
            if (TransactionAfterCommitExecutor.isKeyRegistered(dedupKey)) {
                continue;
            }
            boolean durable = insertDurableOutboxEvent(tenantId, domain, false);
            afterCommit(dedupKey, () -> runWithCapturedTenant(tenantId, () -> {
                try {
                    cacheEpoch.bump(tenantId, domain);
                    if (dirtyDomainTracker != null) {
                        dirtyDomainTracker.clear(tenantId, domain);
                    }
                    cacheMetrics.recordInvalidateSuccess(domain.name());
                } catch (RuntimeException ex) {
                    log.error("Failed to bump cache epoch tenantId={} domain={}: {}",
                            tenantId, domain, ex.getMessage());
                    cacheMetrics.recordInvalidateFailure(domain.name());
                    recordRetry(tenantId, domain, false, durable);
                }
            }));
        }
    }

    public void bumpGlobalEpochAfterCommit(CacheDomain... domains) {
        if (domains == null || domains.length == 0) {
            return;
        }
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        for (CacheDomain domain : domains) {
            if (domain == null) {
                continue;
            }
            String dedupKey = "cache:bumpGlobalEpoch:" + domain.name();
            if (TransactionAfterCommitExecutor.isKeyRegistered(dedupKey)) {
                continue;
            }
            boolean durable = insertDurableOutboxEvent(capturedTenantId, domain, true);
            afterCommit(dedupKey, () -> runWithCapturedTenant(capturedTenantId, () -> {
                try {
                    cacheEpoch.bumpGlobal(domain);
                    if (dirtyDomainTracker != null) {
                        dirtyDomainTracker.clearGlobal(domain);
                    }
                    cacheMetrics.recordInvalidateSuccess(domain.name());
                } catch (RuntimeException ex) {
                    log.error("Failed to bump global cache epoch domain={}: {}", domain, ex.getMessage());
                    cacheMetrics.recordInvalidateFailure(domain.name());
                    recordRetry(capturedTenantId, domain, true, durable);
                }
            }));
        }
    }

    /**
     * Transactional outbox for critical domains: inserts the invalidation event inside the active business
     * transaction. Intentionally fail-closed (no catch): the event and the business change commit or roll back together.
     *
     * @return {@code true} when an event row was inserted in the current transaction
     */
    private boolean insertDurableOutboxEvent(UUID tenantId, CacheDomain domain, boolean global) {
        if (!CRITICAL_DOMAINS.contains(domain)
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return false;
        }
        if (!global && tenantId == null) {
            return false;
        }
        ProjectionOutboxService outboxService = outboxServiceProvider == null
                ? null
                : outboxServiceProvider.getIfAvailable();
        if (outboxService == null) {
            return false;
        }
        outboxService.enqueueCacheInvalidationInCurrentTx(tenantId, domain.name(), global);
        return true;
    }

    /**
     * Called when the Redis fast path failed. Marks the domain dirty (best effort, in-memory) and, unless an outbox
     * event was already inserted in the business transaction, inserts one in a dedicated transaction.
     */
    private void recordRetry(UUID tenantId, CacheDomain domain, boolean global, boolean alreadyDurable) {
        if (dirtyDomainTracker != null) {
            if (global) {
                dirtyDomainTracker.markGlobalDirty(domain);
            } else {
                dirtyDomainTracker.markDirty(tenantId, domain);
            }
        }
        if (alreadyDurable || (!global && tenantId == null)) {
            return;
        }
        ProjectionOutboxService outboxService = outboxServiceProvider == null
                ? null
                : outboxServiceProvider.getIfAvailable();
        if (outboxService == null) {
            log.error("ProjectionOutboxService unavailable; cannot enqueue cache invalidation retry domain={} global={}",
                    domain, global);
            return;
        }
        try {
            outboxService.enqueueCacheInvalidation(tenantId, domain.name(), global);
        } catch (RuntimeException ex) {
            log.error("Failed to enqueue cache invalidation retry tenantId={} domain={} global={}: {}",
                    tenantId, domain, global, ex.getMessage());
            cacheMetrics.recordInvalidateFailure("retry_enqueue");
        }
    }

    private static void runWithCapturedTenant(UUID tenantId, Runnable action) {
        if (tenantId == null) {
            action.run();
        } else {
            TenantContext.runWithTenant(tenantId, action);
        }
    }
}
