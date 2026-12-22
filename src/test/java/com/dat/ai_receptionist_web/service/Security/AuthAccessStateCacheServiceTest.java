package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthAccessStateCacheServiceTest {
    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;
    @Mock SetOperations<String, String> setOps;
    @Mock CacheMetrics cacheMetrics;

    AuthAccessStateCacheService cacheService;
    ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        cacheService = new AuthAccessStateCacheService(redisTemplate, objectMapper);
        ReflectionTestUtils.setField(cacheService, "cacheMetrics", cacheMetrics);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void putsViaLuaScriptAndGetsCachedAccessState() throws Exception {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(10), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 3L, Map.of("MANAGER", 7L)
        );
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        cacheService.put(sessionId, userId, state);

        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of(
                        "default:v1:auth:access-state:" + sessionId + ":" + userId,
                        "default:v1:auth:revoked:" + sessionId,
                        "default:v1:auth:user-sessions:" + userId
                )),
                anyString(),
                anyString(),
                eq(sessionId.toString()),
                eq(String.valueOf(Duration.ofDays(1).toSeconds()))
        );

        String json = objectMapper.writeValueAsString(state);
        when(valueOps.get("default:v1:auth:access-state:" + sessionId + ":" + userId)).thenReturn(json);

        Optional<AuthAccessStateCacheService.CachedAccessState> loaded = cacheService.get(sessionId, userId);
        assertThat(loaded).isPresent();
        assertThat(loaded.get().authorizationVersion()).isEqualTo(3L);
        assertThat(loaded.get().rolePermissionVersions()).containsEntry("MANAGER", 7L);
        verify(cacheMetrics).recordHit(AuthAccessStateCacheService.CACHE_NAME);
    }

    @Test
    void returnsEmptyAndRecordsMissWhenAbsent() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(null);

        assertThat(cacheService.get(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
        verify(cacheMetrics).recordMiss(AuthAccessStateCacheService.CACHE_NAME);
    }

    @Test
    void returnsEmptySilentlyWhenRedisFails() {
        when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("Redis down"));
        assertThat(cacheService.get(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
        verify(cacheMetrics).recordError(AuthAccessStateCacheService.CACHE_NAME, "get");
    }

    @Test
    void evictSessionSetsTombstoneDeletesStateAndRemovesFromUserSet() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        cacheService.evictSessionNow(sessionId, userId);

        verify(valueOps).set("default:v1:auth:revoked:" + sessionId, "1", Duration.ofMinutes(5));
        verify(redisTemplate).delete("default:v1:auth:access-state:" + sessionId + ":" + userId);
        verify(setOps).remove("default:v1:auth:user-sessions:" + userId, sessionId.toString());
        verify(cacheMetrics).recordInvalidateSuccess(AuthAccessStateCacheService.CACHE_NAME);
    }

    @Test
    void evictsUserSessionsWithoutTombstoneOnlyAfterTransactionCommits() {
        UUID userId = UUID.randomUUID();
        UUID s1 = UUID.randomUUID();
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(setOps.members("default:v1:auth:user-sessions:" + userId)).thenReturn(Set.of(s1.toString()));

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        cacheService.evictUserSessionsAfterCommit(userId);

        verify(redisTemplate, never()).delete(anyCollection());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
        verify(redisTemplate).delete(List.of(
                "default:v1:auth:user-sessions:" + userId,
                "default:v1:auth:access-state:" + s1 + ":" + userId
        ));
        verify(cacheMetrics).recordInvalidateSuccess(AuthAccessStateCacheService.CACHE_NAME);
    }

    @Test
    void evictNonRevokedSessionDeletesStateWithoutSettingTombstone() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        cacheService.evictSessionNow(sessionId, userId, false);

        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
        verify(redisTemplate).delete("default:v1:auth:access-state:" + sessionId + ":" + userId);
        verify(setOps).remove("default:v1:auth:user-sessions:" + userId, sessionId.toString());
        verify(cacheMetrics).recordInvalidateSuccess(AuthAccessStateCacheService.CACHE_NAME);
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictRevokedSessionFailureEnqueuesOutboxRetry() {
        UUID tenantId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        ProjectionOutboxService outbox = mock(ProjectionOutboxService.class);
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outbox);
        ReflectionTestUtils.setField(cacheService, "projectionOutboxServiceProvider", provider);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("Redis down"))
                .when(valueOps).set(eq("default:v1:auth:revoked:" + sessionId), eq("1"), any(Duration.class));

        cacheService.evictSessionNow(sessionId, userId, true);

        verify(cacheMetrics).recordInvalidateFailure(AuthAccessStateCacheService.CACHE_NAME);
        verify(outbox).enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictRevokedSessionOutboxEnqueueFailure_recordsMetricAndDoesNotThrow() {
        UUID tenantId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        ProjectionOutboxService outbox = mock(ProjectionOutboxService.class);
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outbox);
        doThrow(new RuntimeException("db down"))
                .when(outbox).enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, true);
        ReflectionTestUtils.setField(cacheService, "projectionOutboxServiceProvider", provider);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("Redis down"))
                .when(valueOps).set(eq("default:v1:auth:revoked:" + sessionId), eq("1"), any(Duration.class));

        cacheService.evictSessionNow(sessionId, userId, true);

        verify(cacheMetrics).recordInvalidateFailure("auth_revoke_enqueue");
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictRevokedSessionFailureWithoutTenantIdStillEnqueuesOutboxRetry() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        TenantContext.clear();

        ProjectionOutboxService outbox = mock(ProjectionOutboxService.class);
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outbox);
        ReflectionTestUtils.setField(cacheService, "projectionOutboxServiceProvider", provider);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("Redis down"))
                .when(valueOps).set(eq("default:v1:auth:revoked:" + sessionId), eq("1"), any(Duration.class));

        cacheService.evictSessionNow(sessionId, userId, true);

        verify(cacheMetrics).recordInvalidateFailure(AuthAccessStateCacheService.CACHE_NAME);
        verify(outbox).enqueueAuthRevokeInvalidation(null, sessionId, userId, true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictUserSessionsAfterCommitInsideTransactionInsertsDurableOutboxAndSkipsDuplicateRetry() {
        UUID userId = UUID.randomUUID();
        TenantContext.clear();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        ProjectionOutboxService outbox = mock(ProjectionOutboxService.class);
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outbox);
        ReflectionTestUtils.setField(cacheService, "projectionOutboxServiceProvider", provider);

        when(redisTemplate.opsForSet()).thenReturn(setOps);
        doThrow(new RuntimeException("Redis down"))
                .when(setOps).members("default:v1:auth:user-sessions:" + userId);

        cacheService.evictUserSessionsAfterCommit(userId);
        verify(outbox).enqueueAuthRevokeInvalidationInCurrentTx(null, null, userId, false);

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(outbox, never()).enqueueAuthRevokeInvalidation(any(), any(), any(), anyBoolean());
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictSessionAfterCommitInsideTransactionInsertsDurableOutboxAndSkipsDuplicateRetry() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        TenantContext.clear();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        ProjectionOutboxService outbox = mock(ProjectionOutboxService.class);
        ObjectProvider<ProjectionOutboxService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(outbox);
        ReflectionTestUtils.setField(cacheService, "projectionOutboxServiceProvider", provider);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("Redis down"))
                .when(valueOps).set(eq("default:v1:auth:revoked:" + sessionId), eq("1"), any(Duration.class));

        cacheService.evictSessionAfterCommit(sessionId, userId, true);
        verify(outbox).enqueueAuthRevokeInvalidationInCurrentTx(null, sessionId, userId, true);

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(outbox, never()).enqueueAuthRevokeInvalidation(any(), any(), any(), anyBoolean());
    }

    @Test
    void evictSessionForRetryThrowsInsteadOfSwallowing() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RuntimeException("Redis down"))
                .when(valueOps).set(eq("default:v1:auth:revoked:" + sessionId), eq("1"), any(Duration.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> cacheService.evictSessionForRetry(sessionId, userId, true))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Redis down");
    }

    @Test
    void putWithExpiredStateDoesNotConsumeCircuitBreakerProbe() {
        RedisCircuitBreaker breaker = mock(RedisCircuitBreaker.class);
        ReflectionTestUtils.setField(cacheService, "circuitBreaker", breaker);

        var expiredState = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().minusSeconds(1), UUID.randomUUID(),
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 1L, Map.of()
        );

        cacheService.put(UUID.randomUUID(), UUID.randomUUID(), expiredState);

        verify(breaker, never()).allowRequest();
    }

    @Test
    @SuppressWarnings("unchecked")
    void captureWriteTokenAndPutWithFreshScriptIncludesVersionKeys() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(10), UUID.randomUUID(),
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 3L, Map.of("MANAGER", 7L)
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.multiGet(List.of(
                "default:v1:auth:session-ver:" + sessionId,
                "default:v1:auth:user-ver:" + userId
        ))).thenReturn(java.util.Arrays.asList("5", null));

        AuthAccessStateCacheService.WriteToken token = cacheService.captureWriteToken(sessionId, userId);
        assertThat(token).isEqualTo(new AuthAccessStateCacheService.WriteToken("5", "0"));

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1L);
        cacheService.put(sessionId, userId, state, token);

        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of(
                        "default:v1:auth:access-state:" + sessionId + ":" + userId,
                        "default:v1:auth:revoked:" + sessionId,
                        "default:v1:auth:user-sessions:" + userId,
                        "default:v1:auth:session-ver:" + sessionId,
                        "default:v1:auth:user-ver:" + userId
                )),
                anyString(),
                anyString(),
                eq(sessionId.toString()),
                eq(String.valueOf(Duration.ofDays(1).toSeconds())),
                eq("5"),
                eq("0")
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictNonRevokedSessionBumpsSessionVersionKey() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        cacheService.evictSessionNow(sessionId, userId, false);

        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("default:v1:auth:session-ver:" + sessionId)),
                anyString(),
                eq(String.valueOf(Duration.ofMinutes(10).toMillis()))
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void evictUserSessionsBumpsUserVersionKey() {
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(setOps.members("default:v1:auth:user-sessions:" + userId)).thenReturn(Set.of());

        cacheService.evictUserSessionsForRetry(userId);

        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("default:v1:auth:user-ver:" + userId)),
                anyString(),
                eq(String.valueOf(Duration.ofMinutes(10).toMillis()))
        );
    }
}
