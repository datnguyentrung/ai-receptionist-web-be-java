package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.service.Security.AuthAccessStateCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in integration test exercising real Redis + Lettuce execution of both Lua scripts
 * ({@code INCREMENT_OR_INIT_SCRIPT} in {@link TenantCacheEpoch} and
 * {@code PUT_IF_NOT_REVOKED_SCRIPT} in {@link AuthAccessStateCacheService}),
 * real TTL expiration, and cross-instance epoch visibility.
 * <p>
 * Enable with {@code RUN_REAL_REDIS_TESTS=true} (optional {@code REDIS_TEST_HOST} / {@code REDIS_TEST_PORT}).
 */
@EnabledIfEnvironmentVariable(named = "RUN_REAL_REDIS_TESTS", matches = "true")
class RealRedisCacheIntegrationTest {

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static String testEnvPrefix;

    @BeforeAll
    static void startRedis() {
        String host = System.getenv().getOrDefault("REDIS_TEST_HOST", "localhost");
        int port = Integer.parseInt(System.getenv().getOrDefault("REDIS_TEST_PORT", "6379"));
        testEnvPrefix = "it-" + UUID.randomUUID().toString().substring(0, 8);

        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        connectionFactory = new LettuceConnectionFactory(config);
        connectionFactory.afterPropertiesSet();

        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @AfterAll
    static void stopRedis() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void tenantCacheEpochLuaScript_initializesBumpsSetsTtlAndIsVisibleAcrossInstances() {
        TenantCacheEpoch instanceA = new TenantCacheEpoch(redisTemplate, testEnvPrefix, 1);
        TenantCacheEpoch instanceB = new TenantCacheEpoch(redisTemplate, testEnvPrefix, 1);
        UUID tenantId = UUID.randomUUID();
        String epochKey = instanceA.tenantEpochKey(tenantId, CacheDomain.COURSE);

        try {
            long first = instanceA.bump(tenantId, CacheDomain.COURSE);
            long second = instanceA.bump(tenantId, CacheDomain.COURSE);

            assertThat(first).isPositive();
            assertThat(second).isEqualTo(first + 1L);
            assertThat(instanceB.currentEpoch(tenantId, CacheDomain.COURSE)).isEqualTo(second);

            Long ttlSeconds = redisTemplate.getExpire(epochKey);
            assertThat(ttlSeconds).isNotNull().isGreaterThan(Duration.ofDays(29).toSeconds());
        } finally {
            redisTemplate.delete(epochKey);
        }
    }

    @Test
    void authAccessStateLuaScript_tombstoneBlocksStalePutAndHonorsTtl() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AuthAccessStateCacheService authCache = new AuthAccessStateCacheService(redisTemplate, mapper);

        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        String stateKey = "auth:access-state:" + sessionId + ":" + userId;
        String revokedKey = "auth:revoked:" + sessionId;
        String userSessionsKey = "auth:user-sessions:" + userId;

        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(5), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 1L, Map.of("MEMBER", 1L)
        );

        try {
            // Put succeeds before revoke
            authCache.put(sessionId, userId, state);
            assertThat(authCache.get(sessionId, userId)).isPresent();
            assertThat(redisTemplate.getExpire(stateKey)).isNotNull().isPositive();

            // Revoke sets tombstone and deletes state
            authCache.evictSessionForRetry(sessionId, userId, true);
            assertThat(redisTemplate.opsForValue().get(revokedKey)).isEqualTo("1");
            assertThat(redisTemplate.getExpire(revokedKey)).isNotNull().isPositive();
            assertThat(authCache.get(sessionId, userId)).isEmpty();

            // Stale put after revoke is blocked by real Lua script
            authCache.put(sessionId, userId, state);
            assertThat(authCache.get(sessionId, userId)).isEmpty();

            // Real short TTL expiration check
            String tempKey = testEnvPrefix + ":ttl:" + UUID.randomUUID();
            redisTemplate.opsForValue().set(tempKey, "x", Duration.ofMillis(200));
            Thread.sleep(300L);
            assertThat(redisTemplate.opsForValue().get(tempKey)).isNull();
        } finally {
            redisTemplate.delete(stateKey);
            redisTemplate.delete(revokedKey);
            redisTemplate.delete(userSessionsKey);
        }
    }
}
