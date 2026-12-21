package com.dat.ai_receptionist_web.cache;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class DirtyDomainTrackerTest {

    @Test
    void markDirtyClearAndExpire_forTenantAndGlobalDomains() {
        AtomicLong clock = new AtomicLong(1_000L);
        DirtyDomainTracker tracker = new DirtyDomainTracker(Duration.ofSeconds(10), clock::get);
        UUID tenantId = UUID.randomUUID();

        assertThat(tracker.isDirty(tenantId, CacheDomain.RBAC)).isFalse();
        assertThat(tracker.isGlobalDirty(CacheDomain.PERMISSION)).isFalse();

        tracker.markDirty(tenantId, CacheDomain.RBAC);
        tracker.markGlobalDirty(CacheDomain.PERMISSION);
        assertThat(tracker.isDirty(tenantId, CacheDomain.RBAC)).isTrue();
        assertThat(tracker.isGlobalDirty(CacheDomain.PERMISSION)).isTrue();
        assertThat(tracker.isDirty(tenantId, CacheDomain.COURSE)).isFalse();

        tracker.clear(tenantId, CacheDomain.RBAC);
        assertThat(tracker.isDirty(tenantId, CacheDomain.RBAC)).isFalse();

        // Global expires after TTL
        clock.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(tracker.isGlobalDirty(CacheDomain.PERMISSION)).isFalse();
    }
}
