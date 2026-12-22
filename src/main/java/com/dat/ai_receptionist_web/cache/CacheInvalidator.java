package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import jakarta.annotation.PreDestroy;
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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single entry point for after-commit cache invalidation.
 * Captures tenant context before registering {@code afterCommit} callbacks, deduplicates
 * repeated invalidations within the same transaction, records metrics, and falls back to
 * {@link ProjectionOutboxService} retry for all domains when Redis epoch bumps fail.
 * Critical security/config domains ({@code RBAC}, {@code PERMISSION}, {@code TENANT_CFG})
 * also persist a transactional outbox row inside the active DB transaction before commit
 * so a JVM crash between commit and {@code afterCommit} cannot lose invalidation.
 */
@Component
@Slf4j
public class CacheInvalidator {
    private static final Set<CacheDomain> CRITICAL_DOMAINS = EnumSet.of(
            CacheDomain.RBAC,
            CacheDomain.PERMISSION,
            CacheDomain.TENANT_CFG
    );
    private static final int DURABLE_OUTBOX_GRACE_SECONDS = 10;
    private final CacheManager cacheManager;
    private final TenantCacheEpoch cacheEpoch;
    private final CacheMetrics cacheMetrics;
    private final ObjectProvider<ProjectionOutboxService> outboxServiceProvider;
    private final Executor retryExecutor;
    private final ThreadPoolExecutor ownedRetryPool;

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
        this.ownedRetryPool = createDefaultRetryPool(cacheMetrics);
        this.retryExecutor = this.ownedRetryPool;
    }

    public CacheInvalidator(
            CacheManager cacheManager,
            TenantCacheEpoch cacheEpoch,
            CacheMetrics cacheMetrics,
            ObjectProvider<ProjectionOutboxService> outboxServiceProvider,
            Executor retryExecutor
    ) {
        this.cacheManager = cacheManager;
        this.cacheEpoch = cacheEpoch;
        this.cacheMetrics = cacheMetrics;
        this.outboxServiceProvider = outboxServiceProvider;
        this.ownedRetryPool = null;
        this.retryExecutor = Objects.requireNonNull(retryExecutor, "retryExecutor must not be null");
    }

    public void setDirtyDomainTracker(DirtyDomainTracker dirtyDomainTracker) {
        this.dirtyDomainTracker = dirtyDomainTracker;
    }

    private static ThreadPoolExecutor createDefaultRetryPool(CacheMetrics cacheMetrics) {
        AtomicInteger threadIndex = new AtomicInteger(1);
        return new ThreadPoolExecutor(
                2,
                2,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(256),
                runnable -> {
                    Thread thread = new Thread(runnable, "cache-retry-" + threadIndex.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                },
                (runnable, executor) -> {
                    log.warn("Cache retry queue is full; running retry task on caller thread instead of dropping");
                    if (cacheMetrics != null) {
                        cacheMetrics.recordInvalidateFailure("retry_queue_full");
                    }
                    if (!executor.isShutdown()) {
                        runnable.run();
                    }
                }
        );
    }

    @PreDestroy
    public void shutdown() {
        if (ownedRetryPool != null) {
            ownedRetryPool.shutdown();
        }
    }

    public void submitRetryAsync(UUID tenantId, String label, Runnable task) {
        Objects.requireNonNull(task, "task must not be null");
        String safeLabel = (label == null || label.isBlank()) ? "retry" : label;
        try {
            retryExecutor.execute(() -> runWithCapturedTenant(tenantId, () -> {
                try {
                    task.run();
                } catch (RuntimeException ex) {
                    log.error("Async cache retry failed label={} tenantId={}: {}",
                            safeLabel, tenantId, ex.getMessage());
                    cacheMetrics.recordInvalidateFailure(safeLabel);
                }
            }));
        } catch (RejectedExecutionException ex) {
            log.warn("Async cache retry rejected label={} tenantId={}: {}",
                    safeLabel, tenantId, ex.getMessage());
            cacheMetrics.recordInvalidateFailure("retry_queue_full");
        }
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
            boolean durableEnqueued = tryEnqueueDurableOutbox(tenantId, domain, false);
            afterCommit(dedupKey, () -> runWithCapturedTenant(tenantId, () -> {
                try {
                    cacheEpoch.bump(tenantId, domain);
                    if (dirtyDomainTracker != null) {
                        dirtyDomainTracker.clear(tenantId, domain);
                    }
                    if (durableEnqueued) {
                        completeDurableOutboxBestEffort(tenantId, domain, false);
                    }
                    cacheMetrics.recordInvalidateSuccess(domain.name());
                } catch (RuntimeException ex) {
                    log.error("Failed to bump cache epoch tenantId={} domain={}: {}",
                            tenantId, domain, ex.getMessage());
                    cacheMetrics.recordInvalidateFailure(domain.name());
                    enqueueRetry(tenantId, domain, false);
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
            boolean durableEnqueued = tryEnqueueDurableOutbox(capturedTenantId, domain, true);
            afterCommit(dedupKey, () -> runWithCapturedTenant(capturedTenantId, () -> {
                try {
                    cacheEpoch.bumpGlobal(domain);
                    if (dirtyDomainTracker != null) {
                        dirtyDomainTracker.clearGlobal(domain);
                    }
                    if (durableEnqueued) {
                        completeDurableOutboxBestEffort(capturedTenantId, domain, true);
                    }
                    cacheMetrics.recordInvalidateSuccess(domain.name());
                } catch (RuntimeException ex) {
                    log.error("Failed to bump global cache epoch domain={}: {}", domain, ex.getMessage());
                    cacheMetrics.recordInvalidateFailure(domain.name());
                    enqueueRetry(capturedTenantId, domain, true);
                }
            }));
        }
    }

    private boolean tryEnqueueDurableOutbox(UUID tenantId, CacheDomain domain, boolean global) {
        if (!CRITICAL_DOMAINS.contains(domain) || !TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        ProjectionOutboxService outboxService = outboxServiceProvider == null
                ? null
                : outboxServiceProvider.getIfAvailable();
        if (outboxService == null) {
            return false;
        }
        if (!global && tenantId == null) {
            return false;
        }
        outboxService.enqueueCacheInvalidationInCurrentTx(tenantId, domain.name(), global, DURABLE_OUTBOX_GRACE_SECONDS);
        return true;
    }

    private void completeDurableOutboxBestEffort(UUID tenantId, CacheDomain domain, boolean global) {
        ProjectionOutboxService outboxService = outboxServiceProvider == null
                ? null
                : outboxServiceProvider.getIfAvailable();
        if (outboxService == null) {
            return;
        }
        try {
            outboxService.completeCacheInvalidation(tenantId, domain.name(), global);
        } catch (RuntimeException ex) {
            log.debug("Could not mark durable cache invalidation DONE tenantId={} domain={} global={}: {}",
                    tenantId, domain, global, ex.getMessage());
        }
    }

    private void enqueueRetry(UUID tenantId, CacheDomain domain, boolean global) {
        if (dirtyDomainTracker != null) {
            if (global) {
                dirtyDomainTracker.markGlobalDirty(domain);
            } else {
                dirtyDomainTracker.markDirty(tenantId, domain);
            }
        }
        if (!global && tenantId == null) {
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
        submitRetryAsync(tenantId, "epoch_retry",
                () -> outboxService.enqueueCacheInvalidation(tenantId, domain.name(), global));
    }

    private static void runWithCapturedTenant(UUID tenantId, Runnable action) {
        if (tenantId == null) {
            action.run();
        } else {
            TenantContext.runWithTenant(tenantId, action);
        }
    }
}
