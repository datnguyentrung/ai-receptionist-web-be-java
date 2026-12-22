package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.config.RedisConfig;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RedisCircuitBreakerTest {

    @Test
    void closedToOpenAfterThresholdFailures_andFastFailsDuringOpenWindow() {
        AtomicLong clock = new AtomicLong(1_000L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 3, Duration.ofSeconds(15), clock::get);

        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
        assertThat(breaker.allowRequest()).isTrue();

        breaker.recordFailure();
        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
        assertThat(breaker.isOpen()).isFalse();

        // 3rd consecutive failure opens the circuit
        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);
        assertThat(breaker.isOpen()).isTrue();

        // Fast-fail before open duration elapses
        clock.addAndGet(Duration.ofSeconds(14).toNanos());
        assertThat(breaker.allowRequest()).isFalse();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);
    }

    @Test
    void openToHalfOpenProbeAfterDuration_closesOnSuccess() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 2, Duration.ofSeconds(15), clock::get);

        breaker.recordFailure();
        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        // Advance past open duration -> single probe allowed in HALF_OPEN
        clock.addAndGet(Duration.ofSeconds(15).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.HALF_OPEN);

        // Concurrent second request rejected while probe is in flight
        assertThat(breaker.allowRequest()).isFalse();

        // Probe succeeds -> circuit closes and resumes normal traffic
        breaker.recordSuccess();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
        assertThat(breaker.isOpen()).isFalse();
        assertThat(breaker.allowRequest()).isTrue();
    }

    @Test
    void halfOpenProbeFailure_reopensCircuitForAnotherWindow() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 1, Duration.ofSeconds(10), clock::get);

        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        clock.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.HALF_OPEN);

        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);
        assertThat(breaker.allowRequest()).isFalse();

        // Full new open window must elapse before next probe
        clock.addAndGet(Duration.ofSeconds(9).toNanos());
        assertThat(breaker.allowRequest()).isFalse();

        clock.addAndGet(Duration.ofSeconds(1).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.HALF_OPEN);
    }

    @Test
    void halfOpen_requiresConsecutiveSuccessfulProbes_andFlappingReopens() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(
                true, 1, Duration.ofSeconds(10), Duration.ofSeconds(5), 3, clock::get);

        breaker.recordFailure();
        clock.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(breaker.allowRequest()).isTrue();

        // 1 success is not enough: still HALF_OPEN and next probe is allowed
        breaker.recordSuccess();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.HALF_OPEN);
        assertThat(breaker.allowRequest()).isTrue();

        // Flapping: failure re-opens and resets the success counter
        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        clock.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
        breaker.recordSuccess();
        assertThat(breaker.allowRequest()).isTrue();
        breaker.recordSuccess();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.HALF_OPEN);
        assertThat(breaker.allowRequest()).isTrue();
        breaker.recordSuccess();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
    }

    @Test
    void lateSuccessWhileOpen_doesNotCloseCircuit() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 1, Duration.ofSeconds(10), clock::get);

        breaker.recordFailure();
        breaker.recordSuccess();

        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);
    }

    @Test
    void disabledCircuitBreaker_alwaysAllowsAndIgnoresFailures() {
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(false, 1, Duration.ofSeconds(30), System::nanoTime);

        breaker.recordFailure();
        breaker.recordFailure();

        assertThat(breaker.isEnabled()).isFalse();
        assertThat(breaker.isOpen()).isFalse();
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tenantCacheEpoch_fastFailsReadToUnavailableAndThrowsOnBumpWhenOpen_thenRecovers() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 2, Duration.ofSeconds(15), clock::get);

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        TenantCacheEpoch epoch = new TenantCacheEpoch(redisTemplate, "test", 1);
        ReflectionTestUtils.setField(epoch, "circuitBreaker", breaker);

        UUID tenantId = UUID.randomUUID();
        String key = "test:v1:ep:" + tenantId + ":rbac";
        when(valueOps.get(key)).thenThrow(new RuntimeException("Redis timeout"));

        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        // Open circuit: read fast-fails to UNAVAILABLE_EPOCH (-1L) without hitting Redis; bump throws fast
        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
        assertThatThrownBy(() -> epoch.bump(tenantId, CacheDomain.RBAC))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("circuit breaker is open");
        verify(valueOps, times(2)).get(key);
        verify(valueOps, never()).increment(key);

        // Half-open probe succeeds -> closes circuit
        clock.addAndGet(Duration.ofSeconds(15).toNanos());
        doReturn("9").when(valueOps).get(key);

        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(9L);
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
    }

    @Test
    void halfOpenProbeTimeout_allowsAnotherProbeRequest() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(
                true, 1, Duration.ofSeconds(10), Duration.ofSeconds(5), clock::get);

        breaker.recordFailure();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        clock.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.allowRequest()).isFalse();

        // After probe timeout expires, a new probe is allowed
        clock.addAndGet(Duration.ofSeconds(5).toNanos());
        assertThat(breaker.allowRequest()).isTrue();
    }

    @Test
    void circuitBreakingCacheManager_bypassesUnavailableTokenAndFastFailsWhenOpen() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 1, Duration.ofSeconds(15), clock::get);
        CacheManager delegateManager = mock(CacheManager.class);
        Cache delegateCache = mock(Cache.class);
        when(delegateManager.getCache("roleList")).thenReturn(delegateCache);

        CircuitBreakingCacheManager manager = new CircuitBreakingCacheManager(delegateManager, breaker);
        Cache cache = manager.getCache("roleList");
        assertThat(cache).isNotNull();

        // H3/N1: keys containing unavailable sentinel bypass Redis completely
        String unavailableKey = "tenant:1:rbac:" + TenantCacheEpoch.UNAVAILABLE_TOKEN + ":list";
        assertThat(cache.get(unavailableKey)).isNull();
        cache.put(unavailableKey, "val");
        verifyNoInteractions(delegateCache);

        // H2: failure trips breaker; subsequent calls skip Redis immediately
        when(delegateCache.get("k1")).thenThrow(new RuntimeException("redis down"));
        assertThatThrownBy(() -> cache.get("k1")).isInstanceOf(RuntimeException.class);
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);
        assertThat(cache.get("k1")).isNull();
        verify(delegateCache, times(1)).get("k1");
    }

    @Test
    void redisConfigErrorHandler_notifiesCircuitBreakerOnAllOperations() {
        RedisConfig config = new RedisConfig();
        RedisCircuitBreaker breaker = mock(RedisCircuitBreaker.class);
        CacheMetrics metrics = mock(CacheMetrics.class);
        ReflectionTestUtils.setField(config, "circuitBreaker", breaker);
        ReflectionTestUtils.setField(config, "cacheMetrics", metrics);

        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("roleList");
        CacheErrorHandler handler = config.errorHandler();
        RuntimeException ex = new RuntimeException("connection reset");

        handler.handleCacheGetError(ex, cache, "k1");
        handler.handleCachePutError(ex, cache, "k1", "v1");
        handler.handleCacheEvictError(ex, cache, "k1");
        handler.handleCacheClearError(ex, cache);

        verify(breaker, times(4)).recordFailure();
        verify(metrics).recordError("roleList", "get");
        verify(metrics).recordError("roleList", "put");
        verify(metrics).recordError("roleList", "evict");
        verify(metrics).recordError("roleList", "clear");
    }
}
