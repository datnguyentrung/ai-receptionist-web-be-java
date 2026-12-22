package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CacheInvalidatorTest {

    private CacheManager cacheManager;
    private TenantCacheEpoch cacheEpoch;
    private SimpleMeterRegistry meterRegistry;
    private ProjectionOutboxService outboxService;
    private CacheInvalidator invalidator;

    @BeforeEach
    void setUp() {
        cacheManager = mock(CacheManager.class);
        cacheEpoch = mock(TenantCacheEpoch.class);
        meterRegistry = new SimpleMeterRegistry();
        outboxService = mock(ProjectionOutboxService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outboxService);
        invalidator = new CacheInvalidator(
                cacheManager,
                cacheEpoch,
                new CacheMetrics(meterRegistry),
                provider
        );
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    @Test
    void bumpEpochAfterCommit_outsideTransaction_bumpsImmediatelyAndRecordsSuccess() {
        UUID tenantId = UUID.randomUUID();
        when(cacheEpoch.bump(tenantId, CacheDomain.RBAC)).thenReturn(2L);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);

        verify(cacheEpoch).bump(tenantId, CacheDomain.RBAC);
        assertThat(meterRegistry.counter("cache.invalidate.success", "target", "RBAC").count()).isEqualTo(1.0);
        verifyNoInteractions(outboxService);
    }

    @Test
    void bumpEpochAfterCommit_criticalInsideTransaction_insertsOutboxEventInTxAndDeduplicates() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC, CacheDomain.RBAC);
        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);

        // Simulate TenantContext cleared before afterCommit runs
        TenantContext.clear();
        verifyNoInteractions(cacheEpoch);

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertThat(syncs).hasSize(1);
        syncs.forEach(TransactionSynchronization::afterCommit);

        verify(cacheEpoch, times(1)).bump(tenantId, CacheDomain.RBAC);
        verify(outboxService, times(1)).enqueueCacheInvalidationInCurrentTx(tenantId, "RBAC", false);
        verify(outboxService, never()).enqueueCacheInvalidation(any(), any(), anyBoolean());
        assertThat(TenantContext.getTenantIdOrNull()).isNull();
    }

    @Test
    void bumpEpochAfterCommit_durableOutboxFailure_propagatesSoBusinessTransactionRollsBack() {
        UUID tenantId = UUID.randomUUID();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        doThrow(new RuntimeException("db down"))
                .when(outboxService).enqueueCacheInvalidationInCurrentTx(tenantId, "RBAC", false);

        assertThatThrownBy(() -> invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC))
                .hasMessage("db down");

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        verifyNoInteractions(cacheEpoch);
    }

    @Test
    void bumpEpochAfterCommit_criticalInsideTransaction_redisFailureDoesNotInsertSecondEvent() {
        UUID tenantId = UUID.randomUUID();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(cacheEpoch.bump(tenantId, CacheDomain.RBAC)).thenThrow(new RuntimeException("redis down"));

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(outboxService, times(1)).enqueueCacheInvalidationInCurrentTx(tenantId, "RBAC", false);
        verify(outboxService, never()).enqueueCacheInvalidation(any(), any(), anyBoolean());
        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "RBAC").count()).isEqualTo(1.0);
    }

    @Test
    void bumpEpochAfterCommit_nonCriticalDomainInsideTransaction_skipsPreCommitOutbox() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(outboxService, never()).enqueueCacheInvalidationInCurrentTx(any(), any(), anyBoolean());
        verify(cacheEpoch).bump(tenantId, CacheDomain.COURSE);
    }

    @Test
    void bumpEpochAfterCommit_accessSensitiveDomainsInsideTransaction_insertDurableOutboxEvents() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.ENROLLMENT, CacheDomain.SESSION, CacheDomain.STAFF);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(outboxService).enqueueCacheInvalidationInCurrentTx(tenantId, "ENROLLMENT", false);
        // SESSION caches live 60s; no transactional outbox row, to avoid a second invalidation wave.
        verify(outboxService, never()).enqueueCacheInvalidationInCurrentTx(tenantId, "SESSION", false);
        verify(outboxService).enqueueCacheInvalidationInCurrentTx(tenantId, "STAFF", false);
        verify(outboxService, never()).enqueueCacheInvalidation(any(), any(), anyBoolean());
    }

    @Test
    void bumpEpochAfterCommit_criticalInsideReadOnlyTransaction_skipsPreCommitOutbox() {
        UUID tenantId = UUID.randomUUID();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);

        verify(outboxService, never()).enqueueCacheInvalidationInCurrentTx(any(), any(), anyBoolean());
    }

    @Test
    void bumpEpochAfterCommit_retryEnqueueFailure_recordsMetricAndDoesNotThrow() {
        UUID tenantId = UUID.randomUUID();
        when(cacheEpoch.bump(tenantId, CacheDomain.COURSE)).thenThrow(new RuntimeException("redis down"));
        doThrow(new RuntimeException("db down")).when(outboxService).enqueueCacheInvalidation(tenantId, "COURSE", false);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);

        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "retry_enqueue").count()).isEqualTo(1.0);
    }

    @Test
    void bumpEpochAfterCommit_rbacFailure_enqueuesOutboxRetry() {
        UUID tenantId = UUID.randomUUID();
        when(cacheEpoch.bump(tenantId, CacheDomain.RBAC)).thenThrow(new RuntimeException("redis down"));

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);

        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "RBAC").count()).isEqualTo(1.0);
        verify(outboxService).enqueueCacheInvalidation(tenantId, "RBAC", false);
    }

    @Test
    void bumpGlobalEpochAfterCommit_permissionFailure_enqueuesGlobalOutboxRetry() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        when(cacheEpoch.bumpGlobal(CacheDomain.PERMISSION)).thenThrow(new RuntimeException("redis down"));

        invalidator.bumpGlobalEpochAfterCommit(CacheDomain.PERMISSION);

        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "PERMISSION").count()).isEqualTo(1.0);
        verify(outboxService).enqueueCacheInvalidation(tenantId, "PERMISSION", true);
    }

    @Test
    void bumpEpochAfterCommit_nonCriticalDomainFailure_alsoEnqueuesOutboxRetry() {
        UUID tenantId = UUID.randomUUID();
        when(cacheEpoch.bump(tenantId, CacheDomain.COURSE)).thenThrow(new RuntimeException("redis down"));

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);

        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "COURSE").count()).isEqualTo(1.0);
        verify(outboxService).enqueueCacheInvalidation(tenantId, "COURSE", false);
    }

    @Test
    void bumpCurrentTenantEpochAfterCommit_missingTenant_recordsFailureAndSkips() {
        TenantContext.clear();

        invalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.RBAC);

        assertThat(meterRegistry.counter("cache.invalidate.failure", "target", "missing_tenant").count()).isEqualTo(1.0);
        verifyNoInteractions(cacheEpoch, outboxService);
    }

    @Test
    void bumpFailureMarksDirtyAndSuccessClearsDirty() {
        UUID tenantId = UUID.randomUUID();
        DirtyDomainTracker tracker = new DirtyDomainTracker();
        invalidator.setDirtyDomainTracker(tracker);

        when(cacheEpoch.bump(tenantId, CacheDomain.COURSE))
                .thenThrow(new RuntimeException("redis down"))
                .thenReturn(10L);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
        assertThat(tracker.isDirty(tenantId, CacheDomain.COURSE)).isTrue();
        verify(outboxService).enqueueCacheInvalidation(tenantId, "COURSE", false);

        invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
        assertThat(tracker.isDirty(tenantId, CacheDomain.COURSE)).isFalse();
    }

    @Test
    void evictKeyAndCacheAfterCommit_delegatesToCacheManagerAndRecordsMetrics() {
        Cache cache = mock(Cache.class);
        when(cacheManager.getCache("tenantByPath")).thenReturn(cache);

        invalidator.evictKeyAfterCommit("tenantByPath", "demo");
        invalidator.evictCacheAfterCommit("tenantByPath");

        verify(cache).evict("demo");
        verify(cache).clear();
        assertThat(meterRegistry.counter("cache.invalidate.success", "target", "tenantByPath").count()).isEqualTo(2.0);
    }

}
