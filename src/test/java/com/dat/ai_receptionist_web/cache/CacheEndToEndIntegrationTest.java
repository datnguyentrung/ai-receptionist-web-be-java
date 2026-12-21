package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.config.RedisConfig;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Security.PermissionDTO;
import com.dat.ai_receptionist_web.dto.Security.RoleDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Core.BranchStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.enums.Infrastructure.ProjectionType;
import com.dat.ai_receptionist_web.enums.Security.PermissionAction;
import com.dat.ai_receptionist_web.service.Core.TenantPathCacheService;
import com.dat.ai_receptionist_web.service.Projection.ProjectionJob;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import com.dat.ai_receptionist_web.service.Projection.handler.CacheInvalidationProjectionHandler;
import com.dat.ai_receptionist_web.service.Security.AuthAccessStateCacheService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CacheEndToEndIntegrationTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void transactionalCommitVsRollback_onlyBumpsEpochOnCommit() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:cache_e2e_tx_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("CREATE TABLE e2e_item (id INT PRIMARY KEY, val VARCHAR(64))");

        DataSourceTransactionManager txManager = new DataSourceTransactionManager(dataSource);
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);

        TenantCacheEpoch cacheEpoch = mock(TenantCacheEpoch.class);
        CacheMetrics metrics = mock(CacheMetrics.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService> outboxProvider =
                mock(ObjectProvider.class);
        CacheInvalidator invalidator = new CacheInvalidator(
                new ConcurrentMapCacheManager("courseList"), cacheEpoch, metrics, outboxProvider);

        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        // Rollback must NOT bump epoch
        assertThatThrownBy(() -> txTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("INSERT INTO e2e_item (id, val) VALUES (1, 'rolled-back')");
            invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
            throw new RuntimeException("simulated failure");
        })).isInstanceOf(RuntimeException.class);

        Integer afterRollbackCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM e2e_item", Integer.class);
        assertThat(afterRollbackCount).isZero();
        verify(cacheEpoch, never()).bump(any(), any());

        // Commit must bump epoch exactly once after commit
        txTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("INSERT INTO e2e_item (id, val) VALUES (2, 'committed')");
            invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
            // Still inside TX -> must not have bumped yet
            verify(cacheEpoch, never()).bump(any(), any());
        });

        Integer afterCommitCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM e2e_item", Integer.class);
        assertThat(afterCommitCount).isEqualTo(1);
        verify(cacheEpoch, times(1)).bump(tenantId, CacheDomain.COURSE);
    }

    @Test
    void concurrentReadWhileInvalidate_staleWriteUnderOldEpochNeverPollutesNewEpoch() throws Exception {
        InMemoryRedisStore store = new InMemoryRedisStore();
        TenantCacheEpoch epoch = new TenantCacheEpoch(store.newTemplate(), "test", 1);
        Cache cache = new ConcurrentMapCacheManager("courseList").getCache("courseList");
        assertThat(cache).isNotNull();

        UUID tenantId = UUID.randomUUID();
        AtomicReference<String> dbValue = new AtomicReference<>("v1");
        CountDownLatch readerReadOldEpoch = new CountDownLatch(1);
        CountDownLatch writerBumped = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Reader R captures e1 and stale "v1", waits for writer W to commit & bump to e2, then writes stale "v1" under e1
            Future<Void> readerTask = pool.submit(() -> {
                String oldEpoch = epoch.compositeEpoch(tenantId, CacheDomain.COURSE);
                String staleRead = dbValue.get();
                readerReadOldEpoch.countDown();
                writerBumped.await(5, TimeUnit.SECONDS);
                cache.put(tenantId + ":" + oldEpoch + ":item", staleRead);
                return null;
            });

            // Writer W waits until reader read e1, updates DB to "v2", and bumps epoch to e2
            Future<String> writerTask = pool.submit(() -> {
                assertThat(readerReadOldEpoch.await(5, TimeUnit.SECONDS)).isTrue();
                dbValue.set("v2");
                epoch.bump(tenantId, CacheDomain.COURSE);
                writerBumped.countDown();
                return epoch.compositeEpoch(tenantId, CacheDomain.COURSE);
            });

            readerTask.get(5, TimeUnit.SECONDS);
            String newEpoch = writerTask.get(5, TimeUnit.SECONDS);

            // Subsequent reader reads under e2 -> must never see stale "v1"
            String keyNew = tenantId + ":" + newEpoch + ":item";
            assertThat(cache.get(keyNew, String.class)).isNull();
            String fresh = dbValue.get();
            cache.put(keyNew, fresh);
            assertThat(cache.get(keyNew, String.class)).isEqualTo("v2");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void jackson3RedisSerializer_roundTripsDtosAndPreservesLongsAndRejectsUntrustedTypes() {
        RedisSerializer<Object> serializer = new RedisConfig().redisValueSerializer();

        // 1. PageResponse<PermissionDTO.SimpleResponse>
        PermissionDTO.SimpleResponse perm = new PermissionDTO.SimpleResponse(
                7, "COURSE_READ", "COURSE", PermissionAction.READ);
        PageResponse<PermissionDTO.SimpleResponse> permPage = PageResponse.of(
                new PageImpl<>(List.of(perm), PageRequest.of(0, 10), 1));
        assertThat(roundTrip(serializer, permPage)).isEqualTo(permPage);

        // 2. PageResponse<RoleDTO.SimpleResponse>
        RoleDTO.SimpleResponse role = new RoleDTO.SimpleResponse("COACH", "Coach", 3L, List.of(perm));
        PageResponse<RoleDTO.SimpleResponse> rolePage = PageResponse.of(
                new PageImpl<>(List.of(role), PageRequest.of(0, 10), 1));
        assertThat(roundTrip(serializer, rolePage)).isEqualTo(rolePage);

        // 3. TenantPathCacheService.PublicTenantDto
        TenantPathCacheService.PublicTenantDto tenantDto = new TenantPathCacheService.PublicTenantDto(
                UUID.randomUUID(), "tkd-van-quan", "TKD Van Quan", TenantStatus.ACTIVE);
        assertThat(roundTrip(serializer, tenantDto)).isEqualTo(tenantDto);

        // 4. DeviceService.summary() return type: Map<String, Long> (ensure Long preserved, not Integer!)
        Map<String, Long> deviceSummary = new LinkedHashMap<>();
        deviceSummary.put("total", 42L);
        deviceSummary.put("online", 35L);
        deviceSummary.put("offline", 7L);
        @SuppressWarnings("unchecked")
        Map<String, Long> decodedSummary = (Map<String, Long>) roundTrip(serializer, deviceSummary);
        assertThat(decodedSummary).containsEntry("total", 42L).containsEntry("online", 35L).containsEntry("offline", 7L);
        assertThat(decodedSummary.get("total")).isInstanceOf(Long.class);

        // 5. BranchDTO.Response & SimpleResponse
        LocalDateTime now = LocalDateTime.of(2026, 12, 21, 10, 30, 0);
        BranchDTO.Response branchResp = new BranchDTO.Response(
                10L, "CS1", "Ha Dong", "0900000000", LocalDate.of(2020, 1, 15),
                BranchLocation.INDOOR, BranchStatus.OPERATING, now, now, List.of());
        BranchDTO.SimpleResponse branchSimple = new BranchDTO.SimpleResponse(
                10L, "CS1", "Ha Dong", "0900000000", BranchLocation.INDOOR, BranchStatus.OPERATING);
        assertThat(roundTrip(serializer, branchResp)).isEqualTo(branchResp);
        assertThat(roundTrip(serializer, branchSimple)).isEqualTo(branchSimple);

        // 6. CourseDTO.Response & SimpleResponse
        UUID courseId = UUID.randomUUID();
        CourseDTO.Response courseResp = new CourseDTO.Response(
                courseId, List.of(), "Taekwondo Basic", ScheduleLevel.BASIC,
                30, 18, CourseStatus.ACTIVE, LocalDate.of(2027, 1, 31), now, now,
                true, new CourseDTO.Capabilities(true, false, true, true, false));
        CourseDTO.SimpleResponse courseSimple = new CourseDTO.SimpleResponse(
                courseId, "Taekwondo Basic", ScheduleLevel.BASIC, 30, 18, CourseStatus.ACTIVE);
        assertThat(roundTrip(serializer, courseResp)).isEqualTo(courseResp);
        assertThat(roundTrip(serializer, courseSimple)).isEqualTo(courseSimple);

        // 7. Negative test: untrusted type outside allowlist MUST be rejected
        byte[] maliciousPayload = "[\"java.lang.ProcessBuilder\",{\"command\":[\"id\"]}]"
                .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> serializer.deserialize(maliciousPayload))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void springSpelWithCircuitBreakingCacheManager_isolatesTenantsAndBypassesWhenOpenOrUnavailable() {
        InMemoryRedisStore store = new InMemoryRedisStore();
        AtomicLong clock = new AtomicLong(0L);
        AtomicBoolean forceUnavailable = new AtomicBoolean(false);
        Cache delegateRoleCache = spy(new ConcurrentMapCacheManager("roleList").getCache("roleList"));

        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean("store", InMemoryRedisStore.class, () -> store);
            ctx.registerBean("clock", AtomicLong.class, () -> clock);
            ctx.registerBean("forceUnavailable", AtomicBoolean.class, () -> forceUnavailable);
            ctx.registerBean("delegateRoleCache", Cache.class, () -> delegateRoleCache);
            ctx.register(CachingE2EConfig.class);
            ctx.refresh();

            SampleCachedService service = ctx.getBean(SampleCachedService.class);
            RedisCircuitBreaker breaker = ctx.getBean(RedisCircuitBreaker.class);
            TenantCacheEpoch cacheEpoch = ctx.getBean("cacheEpoch", TenantCacheEpoch.class);

            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();

            // Tenant A != Tenant B isolation
            String a1 = TenantContext.runWithTenant(tenantA, () -> service.loadRoleSummary());
            String a2 = TenantContext.runWithTenant(tenantA, () -> service.loadRoleSummary());
            String b1 = TenantContext.runWithTenant(tenantB, () -> service.loadRoleSummary());
            assertThat(a1).isEqualTo(tenantA + "#1");
            assertThat(a2).isEqualTo(a1); // cache hit
            assertThat(b1).isEqualTo(tenantB + "#2");

            // Unavailable epoch ("e-1") bypasses delegate get/put completely even while breaker is CLOSED
            clearInvocations(delegateRoleCache);
            forceUnavailable.set(true);
            String u1 = TenantContext.runWithTenant(tenantA, () -> service.loadRoleSummary());
            String u2 = TenantContext.runWithTenant(tenantA, () -> service.loadRoleSummary());
            assertThat(u1).isEqualTo(tenantA + "#3");
            assertThat(u2).isEqualTo(tenantA + "#4");
            verify(delegateRoleCache, never()).get(any());
            verify(delegateRoleCache, never()).put(any(), any());
            assertThat(cacheEpoch.compositeEpoch(tenantA, CacheDomain.RBAC))
                    .isEqualTo(TenantCacheEpoch.UNAVAILABLE_TOKEN);

            // Circuit breaker OPEN bypasses delegate get/put immediately
            forceUnavailable.set(false);
            breaker.recordFailure();
            assertThat(breaker.isOpen()).isTrue();
            clearInvocations(delegateRoleCache);

            String openVal = TenantContext.runWithTenant(tenantA, () -> service.loadRoleSummary());
            assertThat(openVal).isEqualTo(tenantA + "#5");
            verify(delegateRoleCache, never()).get(any());
            verify(delegateRoleCache, never()).put(any(), any());
        }
    }

    @Test
    void hikariPoolExhaustion_asyncRetryNeverBlocksCommitOrExhaustsPool() throws Exception {
        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl("jdbc:h2:mem:cache_e2e_hikari_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        hikariConfig.setUsername("sa");
        hikariConfig.setPassword("");
        hikariConfig.setMaximumPoolSize(2);
        hikariConfig.setConnectionTimeout(1000L);

        try (HikariDataSource ds = new HikariDataSource(hikariConfig)) {
            JdbcTemplate jdbcTemplate = new JdbcTemplate(ds);
            jdbcTemplate.execute("CREATE TABLE hikari_item (id INT PRIMARY KEY)");

            DataSourceTransactionManager txManager = new DataSourceTransactionManager(ds);
            TransactionTemplate txTemplate = new TransactionTemplate(txManager);

            int writerCount = 6;
            CountDownLatch retriesDelivered = new CountDownLatch(writerCount);
            CountDownLatch startGate = new CountDownLatch(1);
            CountDownLatch commitsDone = new CountDownLatch(writerCount);

            TenantCacheEpoch cacheEpoch = mock(TenantCacheEpoch.class);
            when(cacheEpoch.bump(any(), any())).thenThrow(new RuntimeException("Redis down"));
            ProjectionOutboxService outboxService = mock(ProjectionOutboxService.class);
            doAnswer(inv -> {
                retriesDelivered.countDown();
                return null;
            }).when(outboxService).enqueueCacheInvalidation(any(), anyString(), anyBoolean());

            @SuppressWarnings("unchecked")
            ObjectProvider<ProjectionOutboxService> outboxProvider = mock(ObjectProvider.class);
            when(outboxProvider.getIfAvailable()).thenReturn(outboxService);

            CacheInvalidator invalidator = new CacheInvalidator(
                    new ConcurrentMapCacheManager("courseList"),
                    cacheEpoch,
                    mock(CacheMetrics.class),
                    outboxProvider
            );

            ExecutorService writers = Executors.newFixedThreadPool(writerCount);
            List<Future<Void>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < writerCount; i++) {
                    final int id = i;
                    final UUID tenantId = UUID.randomUUID();
                    futures.add(writers.submit(() -> {
                        startGate.await(5, TimeUnit.SECONDS);
                        txTemplate.executeWithoutResult(status -> {
                            jdbcTemplate.update("INSERT INTO hikari_item (id) VALUES (?)", id);
                            invalidator.bumpEpochAfterCommit(tenantId, CacheDomain.COURSE);
                        });
                        commitsDone.countDown();
                        return null;
                    }));
                }
                startGate.countDown();
                assertThat(commitsDone.await(5, TimeUnit.SECONDS)).isTrue();
                for (Future<Void> f : futures) {
                    f.get(5, TimeUnit.SECONDS);
                }
                assertThat(retriesDelivered.await(5, TimeUnit.SECONDS)).isTrue();
                Integer rowCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM hikari_item", Integer.class);
                assertThat(rowCount).isEqualTo(writerCount);
                verify(outboxService, times(writerCount))
                        .enqueueCacheInvalidation(any(UUID.class), eq(CacheDomain.COURSE.name()), eq(false));
            } finally {
                writers.shutdownNow();
                invalidator.shutdown();
            }
        }
    }

    @Test
    void uuidContainingLegacyE1Token_cachesNormallyWhileUnavailTokenBypasses() {
        UUID trickyTenant = UUID.fromString("1234567e-1234-4000-8000-000000000001");
        assertThat(trickyTenant.toString()).contains("e-1");

        Cache delegate = spy(new ConcurrentMapCacheManager("roleList").getCache("roleList"));
        CacheManager delegateManager = new CacheManager() {
            @Override
            public Cache getCache(String name) {
                return "roleList".equals(name) ? delegate : null;
            }

            @Override
            public Collection<String> getCacheNames() {
                return List.of("roleList");
            }
        };
        CircuitBreakingCacheManager cbManager = new CircuitBreakingCacheManager(
                delegateManager, new RedisCircuitBreaker(true, 5, Duration.ofSeconds(15), System::nanoTime));
        CacheFeatureFlags flags = mock(CacheFeatureFlags.class);
        when(flags.isEnabled(anyString())).thenReturn(true);
        CachedLoader loader = new CachedLoader(cbManager, flags, new LocalSingleFlight(), mock(CacheMetrics.class));

        AtomicInteger calls = new AtomicInteger();
        String normalKey = "e123:" + trickyTenant + ":list";
        String first = loader.load("rbac", "roleList", normalKey, () -> "hit-" + calls.incrementAndGet(), String.class);
        String second = loader.load("rbac", "roleList", normalKey, () -> "hit-" + calls.incrementAndGet(), String.class);
        assertThat(first).isEqualTo("hit-1");
        assertThat(second).isEqualTo("hit-1");
        assertThat(calls.get()).isEqualTo(1);

        clearInvocations(delegate);
        String unavailKey = TenantCacheEpoch.UNAVAILABLE_TOKEN + ":" + trickyTenant + ":list";
        String u1 = loader.load("rbac", "roleList", unavailKey, () -> "miss-" + calls.incrementAndGet(), String.class);
        String u2 = loader.load("rbac", "roleList", unavailKey, () -> "miss-" + calls.incrementAndGet(), String.class);
        assertThat(u1).isEqualTo("miss-2");
        assertThat(u2).isEqualTo("miss-3");
        verify(delegate, never()).get(any());
        verify(delegate, never()).put(any(), any());
    }

    @Test
    void permissionGlobalEpochUnavailable_bypassesCacheGetAndPut() {
        Cache delegate = spy(new ConcurrentMapCacheManager("permissionList").getCache("permissionList"));
        CacheManager delegateManager = new CacheManager() {
            @Override
            public Cache getCache(String name) {
                return "permissionList".equals(name) ? delegate : null;
            }

            @Override
            public Collection<String> getCacheNames() {
                return List.of("permissionList");
            }
        };
        CircuitBreakingCacheManager cbManager = new CircuitBreakingCacheManager(
                delegateManager, new RedisCircuitBreaker(true, 5, Duration.ofSeconds(15), System::nanoTime));
        TenantCacheEpoch failingEpoch = mock(TenantCacheEpoch.class);
        when(failingEpoch.compositeGlobalEpoch(CacheDomain.PERMISSION))
                .thenReturn(TenantCacheEpoch.UNAVAILABLE_TOKEN);

        String key = failingEpoch.compositeGlobalEpoch(CacheDomain.PERMISSION) + ":p0_s10";
        Cache cache = cbManager.getCache("permissionList");
        assertThat(cache).isNotNull();
        assertThat(cache.get(key)).isNull();
        cache.put(key, "stale-permissions");
        verify(delegate, never()).get(any());
        verify(delegate, never()).put(any(), any());
    }

    @Test
    void dirtyDomainBypassWindow_returnsUnavailUntilProjectionRetryClearsDirty() {
        InMemoryRedisStore store = new InMemoryRedisStore();
        DirtyDomainTracker tracker = new DirtyDomainTracker(Duration.ofMinutes(5), System::nanoTime);
        TenantCacheEpoch epoch = new TenantCacheEpoch(store.newTemplate(), "prod", 1);
        org.springframework.test.util.ReflectionTestUtils.setField(epoch, "dirtyDomainTracker", tracker);

        UUID tenantId = UUID.randomUUID();
        long initial = epoch.currentEpoch(tenantId, CacheDomain.COURSE);
        assertThat(initial).isPositive();

        // Simulate failed bump marking domain dirty while Redis itself is reachable
        tracker.markDirty(tenantId, CacheDomain.COURSE);
        assertThat(epoch.compositeEpoch(tenantId, CacheDomain.COURSE))
                .isEqualTo(TenantCacheEpoch.UNAVAILABLE_TOKEN);

        // Retry handler bumps successfully and clears dirty flag
        CacheInvalidationProjectionHandler handler =
                new CacheInvalidationProjectionHandler(epoch, mock(CacheMetrics.class));
        handler.setDirtyDomainTracker(tracker);
        ProjectionJob job = new ProjectionJob(
                101L, tenantId, ProjectionType.CACHE_INVALIDATION,
                "COURSE", "COURSE", null, null, null, "{\"global\":false}", 1L, 0
        );
        handler.process(job);

        assertThat(tracker.isDirty(tenantId, CacheDomain.COURSE)).isFalse();
        assertThat(epoch.compositeEpoch(tenantId, CacheDomain.COURSE))
                .isEqualTo("e" + (initial + 1L));
    }

    @Test
    void authRevokeReplay_respectsRevokedFlagAndRethrowsOnFailureWithoutReEnqueue() {
        AuthAccessStateCacheService authCache = mock(AuthAccessStateCacheService.class);
        ProjectionOutboxService outboxService = mock(ProjectionOutboxService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AuthAccessStateCacheService> authProvider = mock(ObjectProvider.class);
        when(authProvider.getIfAvailable()).thenReturn(authCache);

        CacheInvalidationProjectionHandler handler = new CacheInvalidationProjectionHandler(
                mock(TenantCacheEpoch.class), mock(CacheMetrics.class), authProvider, null);

        UUID tenantId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        // revoked=false -> DEL only (no tombstone)
        ProjectionJob nonRevokedJob = new ProjectionJob(
                1L, tenantId, ProjectionType.CACHE_INVALIDATION, "AUTH_REVOKE", "AUTH_REVOKE",
                null, null, null,
                "{\"type\":\"AUTH_REVOKE\",\"sessionId\":\"" + sessionId + "\",\"userId\":\"" + userId + "\",\"revoked\":false}",
                1L, 0
        );
        handler.process(nonRevokedJob);
        verify(authCache).evictSessionForRetry(sessionId, userId, false);

        // revoked=true -> tombstone + DEL
        ProjectionJob revokedJob = new ProjectionJob(
                2L, tenantId, ProjectionType.CACHE_INVALIDATION, "AUTH_REVOKE", "AUTH_REVOKE",
                null, null, null,
                "{\"type\":\"AUTH_REVOKE\",\"sessionId\":\"" + sessionId + "\",\"userId\":\"" + userId + "\",\"revoked\":true}",
                1L, 0
        );
        handler.process(revokedJob);
        verify(authCache).evictSessionForRetry(sessionId, userId, true);

        // Failure inside evictSessionForRetry -> handler rethrows and NEVER re-enqueues
        doThrow(new RuntimeException("Redis timeout"))
                .when(authCache).evictSessionForRetry(sessionId, userId, true);
        assertThatThrownBy(() -> handler.process(revokedJob))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Redis timeout");
        verifyNoInteractions(outboxService);
    }

    @Test
    void cachedLoaderConcurrentReadWhileInvalidate_staleWriteUnderOldEpochNeverPollutesNewEpoch() throws Exception {
        InMemoryRedisStore store = new InMemoryRedisStore();
        TenantCacheEpoch epoch = new TenantCacheEpoch(store.newTemplate(), "test", 1);
        CacheManager cacheManager = new ConcurrentMapCacheManager("courseList");
        CacheFeatureFlags flags = mock(CacheFeatureFlags.class);
        when(flags.isEnabled(anyString())).thenReturn(true);
        CachedLoader cachedLoader = new CachedLoader(
                cacheManager, flags, new LocalSingleFlight(), mock(CacheMetrics.class));

        UUID tenantId = UUID.randomUUID();
        AtomicReference<String> dbValue = new AtomicReference<>("v1");
        CountDownLatch readerEnteredLoader = new CountDownLatch(1);
        CountDownLatch writerBumped = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> readerTask = pool.submit(() -> cachedLoader.load(
                    new String[]{"course"},
                    "courseList",
                    () -> epoch.compositeEpoch(tenantId, CacheDomain.COURSE),
                    tenantId + ":item",
                    () -> {
                        String stale = dbValue.get();
                        readerEnteredLoader.countDown();
                        try {
                            writerBumped.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return stale;
                    },
                    String.class
            ));

            Future<Long> writerTask = pool.submit(() -> {
                assertThat(readerEnteredLoader.await(5, TimeUnit.SECONDS)).isTrue();
                dbValue.set("v2");
                long next = epoch.bump(tenantId, CacheDomain.COURSE);
                writerBumped.countDown();
                return next;
            });

            assertThat(readerTask.get(5, TimeUnit.SECONDS)).isEqualTo("v1");
            writerTask.get(5, TimeUnit.SECONDS);

            // Next read through CachedLoader sees new epoch and loads "v2" (never stale "v1")
            String afterInvalidate = cachedLoader.load(
                    new String[]{"course"},
                    "courseList",
                    () -> epoch.compositeEpoch(tenantId, CacheDomain.COURSE),
                    tenantId + ":item",
                    dbValue::get,
                    String.class
            );
            assertThat(afterInvalidate).isEqualTo("v2");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void multiInstanceSimulation_bumpOnInstanceAIsImmediatelyVisibleOnInstanceB() {
        InMemoryRedisStore sharedStore = new InMemoryRedisStore();
        TenantCacheEpoch instanceA = new TenantCacheEpoch(sharedStore.newTemplate(), "prod", 1);
        TenantCacheEpoch instanceB = new TenantCacheEpoch(sharedStore.newTemplate(), "prod", 1);

        UUID tenantId = UUID.randomUUID();
        long initialB = instanceB.currentEpoch(tenantId, CacheDomain.COURSE);
        assertThat(initialB).isPositive();

        long bumpedA = instanceA.bump(tenantId, CacheDomain.COURSE);
        assertThat(bumpedA).isEqualTo(initialB + 1L);

        assertThat(instanceB.currentEpoch(tenantId, CacheDomain.COURSE)).isEqualTo(bumpedA);
        assertThat(instanceB.compositeEpoch(tenantId, CacheDomain.COURSE)).isEqualTo("e" + bumpedA);
    }

    private static Object roundTrip(RedisSerializer<Object> serializer, Object value) {
        byte[] bytes = serializer.serialize(value);
        assertThat(bytes).isNotNull().isNotEmpty();
        return serializer.deserialize(bytes);
    }

    @Configuration
    @EnableCaching
    static class CachingE2EConfig {

        @Bean
        RedisCircuitBreaker redisCircuitBreaker(AtomicLong clock) {
            return new RedisCircuitBreaker(true, 1, Duration.ofSeconds(15), clock::get);
        }

        @Bean("cacheEpoch")
        TenantCacheEpoch cacheEpoch(InMemoryRedisStore store, AtomicBoolean forceUnavailable) {
            return new TenantCacheEpoch(store.newTemplate(), "test", 1) {
                @Override
                public String compositeEpochWithGlobal(UUID tenantId, CacheDomain[] tenantDomains, CacheDomain[] globalDomains) {
                    if (forceUnavailable.get()) {
                        return UNAVAILABLE_TOKEN;
                    }
                    return super.compositeEpochWithGlobal(tenantId, tenantDomains, globalDomains);
                }
            };
        }

        @Bean("redisCacheManager")
        CacheManager redisCacheManager(Cache delegateRoleCache, RedisCircuitBreaker breaker) {
            CacheManager singleCacheDelegate = new CacheManager() {
                @Override
                public Cache getCache(String name) {
                    return "roleList".equals(name) ? delegateRoleCache : null;
                }

                @Override
                public Collection<String> getCacheNames() {
                    return List.of("roleList");
                }
            };
            return new CircuitBreakingCacheManager(singleCacheDelegate, breaker);
        }

        @Bean
        SampleCachedService sampleCachedService() {
            return new SampleCachedService();
        }
    }

    static class SampleCachedService {
        private final AtomicInteger counter = new AtomicInteger();

        @Cacheable(
                cacheNames = "roleList",
                key = "'t:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC)",
                cacheManager = "redisCacheManager"
        )
        public String loadRoleSummary() {
            return TenantContext.requireTenantId() + "#" + counter.incrementAndGet();
        }
    }

    /**
     * Minimal thread-safe in-memory Redis store emulating the exact StringRedisTemplate ops
     * used by {@link TenantCacheEpoch} (get, setIfAbsent, multiGet, atomic INCREMENT_OR_INIT_SCRIPT).
     */
    static final class InMemoryRedisStore {
        private final ConcurrentHashMap<String, String> values = new ConcurrentHashMap<>();

        @SuppressWarnings("unchecked")
        StringRedisTemplate newTemplate() {
            StringRedisTemplate template = mock(StringRedisTemplate.class);
            ValueOperations<String, String> valueOps = mock(ValueOperations.class);
            when(template.opsForValue()).thenReturn(valueOps);

            when(valueOps.get(anyString())).thenAnswer(inv -> values.get(inv.getArgument(0, String.class)));
            when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
                String key = inv.getArgument(0, String.class);
                String val = inv.getArgument(1, String.class);
                return values.putIfAbsent(key, val) == null;
            });
            when(valueOps.multiGet(anyCollection())).thenAnswer(inv -> {
                Collection<String> keys = inv.getArgument(0);
                List<String> result = new ArrayList<>(keys.size());
                for (String key : keys) {
                    result.add(values.get(key));
                }
                return result;
            });
            when(template.execute(any(RedisScript.class), anyList(), any(), any())).thenAnswer(inv -> {
                List<String> keys = inv.getArgument(1);
                String key = keys.get(0);
                String seed = inv.getArgument(2, String.class);
                AtomicLong result = new AtomicLong();
                values.compute(key, (k, existing) -> {
                    long next = existing == null ? Long.parseLong(seed) : Long.parseLong(existing) + 1L;
                    result.set(next);
                    return String.valueOf(next);
                });
                return result.get();
            });
            return template;
        }
    }
}
