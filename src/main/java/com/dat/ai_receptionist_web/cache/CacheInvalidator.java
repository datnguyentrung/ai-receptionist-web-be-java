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

import java.util.Objects;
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
 * {@link ProjectionOutboxService} retry for critical security domains ({@code RBAC}, {@code PERMISSION}).
 */
@Component
@Slf4j
public class CacheInvalidator {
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
                    log.warn("Cache retry queue is full; dropping async retry task");
                    if (cacheMetrics != null) {
                        cacheMetrics.recordInvalidateFailure("retry_queue_full");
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

    public void bumpCurrentTenantEpochAfterCommit(CacheDomain... domains) {
        UUID tenantId = TenantContext.getTenantIdOrNull();
        if (tenantId == null) {
            log.warn("Missing tenant context when bumping cache epochs for domains={}; skipping invalidation",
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
                    enqueueRetry(capturedTenantId, domain, true);
                }
            }));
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
