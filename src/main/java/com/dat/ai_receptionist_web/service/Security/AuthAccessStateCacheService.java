package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthAccessStateCacheService {
    static final String CACHE_NAME = "authAccessState";
    static final String ACCESS_STATE_PREFIX = "auth:access-state:";
    static final String REVOKED_PREFIX = "auth:revoked:";
    static final String USER_SESSIONS_PREFIX = "auth:user-sessions:";
    private static final Duration USER_SESSIONS_TTL = Duration.ofDays(1);

    private static final DefaultRedisScript<Long> PUT_IF_NOT_REVOKED_SCRIPT = createPutIfNotRevokedScript();

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private CacheMetrics cacheMetrics;

    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;

    @Autowired(required = false)
    private ObjectProvider<ProjectionOutboxService> projectionOutboxServiceProvider;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Value("${app.cache.auth-access-state-ttl:5m}")
    private Duration maxCacheTtl = Duration.ofMinutes(5);

    private static DefaultRedisScript<Long> createPutIfNotRevokedScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText(
                "if redis.call('EXISTS', KEYS[2]) == 0 then " +
                "redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2]); " +
                "redis.call('SADD', KEYS[3], ARGV[3]); " +
                "redis.call('EXPIRE', KEYS[3], ARGV[4]); " +
                "return 1; " +
                "end; " +
                "return 0;"
        );
        return script;
    }

    public Optional<CachedAccessState> get(UUID sessionId, UUID userId) {
        if (sessionId == null || userId == null) {
            return Optional.empty();
        }
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            recordMiss();
            return Optional.empty();
        }
        String raw;
        try {
            raw = redisTemplate.opsForValue().get(stateKey(sessionId, userId));
            recordCircuitSuccess();
        } catch (Exception ex) {
            recordCircuitFailure();
            recordError("get");
            log.warn("Failed to read auth access state from Redis for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
            return Optional.empty();
        }
        try {
            if (raw == null || raw.isBlank()) {
                recordMiss();
                return Optional.empty();
            }
            CachedAccessState state = objectMapper.readValue(raw, CachedAccessState.class);
            recordHit();
            return Optional.of(state);
        } catch (Exception ex) {
            recordError("get");
            log.warn("Failed to deserialize auth access state from Redis for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
            return Optional.empty();
        }
    }

    public void put(UUID sessionId, UUID userId, CachedAccessState state) {
        if (sessionId == null || userId == null || state == null || state.expiresAt() == null) {
            return;
        }
        Duration untilExpiry = Duration.between(LocalDateTime.now(), state.expiresAt());
        if (untilExpiry.isNegative() || untilExpiry.isZero()) {
            return;
        }
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            return;
        }
        Duration maxTtl = effectiveMaxCacheTtl();
        Duration ttl = untilExpiry.compareTo(maxTtl) < 0 ? untilExpiry : maxTtl;
        try {
            String json = objectMapper.writeValueAsString(state);
            List<String> keys = List.of(
                    stateKey(sessionId, userId),
                    revokedKey(sessionId),
                    userSessionsKey(userId)
            );
            redisTemplate.execute(
                    PUT_IF_NOT_REVOKED_SCRIPT,
                    keys,
                    json,
                    String.valueOf(Math.max(1L, ttl.toMillis())),
                    sessionId.toString(),
                    String.valueOf(USER_SESSIONS_TTL.toSeconds())
            );
            recordCircuitSuccess();
        } catch (Exception ex) {
            recordCircuitFailure();
            recordError("put");
            log.warn("Failed to write auth access state to Redis for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
        }
    }

    public void evictRevokedSessionAfterCommit(UUID sessionId, UUID userId) {
        evictSessionAfterCommit(sessionId, userId, true);
    }

    public void evictSessionAfterCommit(UUID sessionId, UUID userId) {
        evictSessionAfterCommit(sessionId, userId, true);
    }

    public void evictSessionAfterCommit(UUID sessionId, UUID userId, boolean revoked) {
        if (sessionId == null || userId == null) {
            return;
        }
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        TransactionAfterCommitExecutor.afterSuccessfulCommit(
                () -> evictSessionNow(sessionId, userId, revoked, capturedTenantId));
    }

    public void evictUserSessionsAfterCommit(UUID userId) {
        if (userId == null) {
            return;
        }
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        TransactionAfterCommitExecutor.afterSuccessfulCommit(
                () -> evictUserSessionsNow(userId, capturedTenantId));
    }

    void evictSessionNow(UUID sessionId, UUID userId) {
        evictSessionNow(sessionId, userId, true, TenantContext.getTenantIdOrNull());
    }

    void evictSessionNow(UUID sessionId, UUID userId, boolean revoked) {
        evictSessionNow(sessionId, userId, revoked, TenantContext.getTenantIdOrNull());
    }

    /**
     * Throwing retry entry point used by {@code CacheInvalidationProjectionHandler}.
     * Must NOT swallow Redis exceptions or enqueue another outbox retry job.
     */
    public void evictSessionForRetry(UUID sessionId, UUID userId, boolean revoked) {
        if (sessionId == null || userId == null) {
            return;
        }
        try {
            if (revoked) {
                redisTemplate.opsForValue().set(revokedKey(sessionId), "1", effectiveMaxCacheTtl());
            }
            redisTemplate.delete(stateKey(sessionId, userId));
            redisTemplate.opsForSet().remove(userSessionsKey(userId), sessionId.toString());
            recordCircuitSuccess();
            recordInvalidateSuccess();
        } catch (Exception ex) {
            recordCircuitFailure();
            recordInvalidateFailure();
            throw ex;
        }
    }

    /**
     * Throwing retry entry point used by {@code CacheInvalidationProjectionHandler}.
     * Must NOT swallow Redis exceptions or enqueue another outbox retry job.
     */
    public void evictUserSessionsForRetry(UUID userId) {
        if (userId == null) {
            return;
        }
        String sessionsKey = userSessionsKey(userId);
        try {
            Set<String> sessionIds = redisTemplate.opsForSet().members(sessionsKey);
            List<String> keysToDelete = new ArrayList<>();
            keysToDelete.add(sessionsKey);
            if (sessionIds != null) {
                for (String rawSessionId : sessionIds) {
                    if (rawSessionId != null && !rawSessionId.isBlank()) {
                        keysToDelete.add(ACCESS_STATE_PREFIX + rawSessionId + ":" + userId);
                    }
                }
            }
            redisTemplate.delete(keysToDelete);
            recordCircuitSuccess();
            recordInvalidateSuccess();
        } catch (Exception ex) {
            recordCircuitFailure();
            recordInvalidateFailure();
            throw ex;
        }
    }

    void evictSessionNow(UUID sessionId, UUID userId, boolean revoked, UUID tenantId) {
        try {
            evictSessionForRetry(sessionId, userId, revoked);
        } catch (Exception ex) {
            log.warn("Failed to evict auth access state from Redis for session={} user={} revoked={}: {}",
                    sessionId, userId, revoked, ex.getMessage());
            enqueueAuthRevokeRetry(tenantId, sessionId, userId, revoked);
        }
    }

    private void evictUserSessionsNow(UUID userId, UUID tenantId) {
        try {
            evictUserSessionsForRetry(userId);
        } catch (Exception ex) {
            log.warn("Failed to evict user auth access states from Redis for user={}: {}",
                    userId, ex.getMessage());
            enqueueAuthRevokeRetry(tenantId, null, userId, false);
        }
    }

    private void enqueueAuthRevokeRetry(UUID tenantId, UUID sessionId, UUID userId, boolean revoked) {
        if (tenantId == null) {
            log.warn("Cannot enqueue AUTH_REVOKE retry without tenantId (sessionId={} userId={} revoked={})",
                    sessionId, userId, revoked);
            if (cacheMetrics != null) {
                cacheMetrics.recordInvalidateFailure("auth_revoke_missing_tenant");
            }
            return;
        }
        if (projectionOutboxServiceProvider == null) {
            return;
        }
        ProjectionOutboxService outbox = projectionOutboxServiceProvider.getIfAvailable();
        if (outbox == null) {
            return;
        }
        Runnable enqueueTask = () -> {
            try {
                outbox.enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, revoked);
            } catch (Exception ex) {
                log.warn("Failed to enqueue AUTH_REVOKE outbox retry tenantId={} sessionId={} userId={} revoked={}: {}",
                        tenantId, sessionId, userId, revoked, ex.getMessage());
            }
        };
        if (cacheInvalidator != null) {
            cacheInvalidator.submitRetryAsync(tenantId, "auth_revoke", enqueueTask);
        } else {
            enqueueTask.run();
        }
    }

    private Duration effectiveMaxCacheTtl() {
        return maxCacheTtl != null ? maxCacheTtl : Duration.ofMinutes(5);
    }

    private void recordHit() {
        if (cacheMetrics != null) {
            cacheMetrics.recordHit(CACHE_NAME);
        }
    }

    private void recordMiss() {
        if (cacheMetrics != null) {
            cacheMetrics.recordMiss(CACHE_NAME);
        }
    }

    private void recordError(String operation) {
        if (cacheMetrics != null) {
            cacheMetrics.recordError(CACHE_NAME, operation);
        }
    }

    private void recordInvalidateSuccess() {
        if (cacheMetrics != null) {
            cacheMetrics.recordInvalidateSuccess(CACHE_NAME);
        }
    }

    private void recordInvalidateFailure() {
        if (cacheMetrics != null) {
            cacheMetrics.recordInvalidateFailure(CACHE_NAME);
        }
    }

    private void recordCircuitSuccess() {
        if (circuitBreaker != null) {
            circuitBreaker.recordSuccess();
        }
    }

    private void recordCircuitFailure() {
        if (circuitBreaker != null) {
            circuitBreaker.recordFailure();
        }
    }

    private String stateKey(UUID sessionId, UUID userId) {
        return ACCESS_STATE_PREFIX + sessionId + ":" + userId;
    }

    private String revokedKey(UUID sessionId) {
        return REVOKED_PREFIX + sessionId;
    }

    private String userSessionsKey(UUID userId) {
        return USER_SESSIONS_PREFIX + userId;
    }

    public record CachedAccessState(
            boolean revoked,
            LocalDateTime expiresAt,
            UUID tenantId,
            String tenantStatus,
            String membershipStatus,
            UUID activeUserPersonId,
            UUID activePersonId,
            String activeRelationshipType,
            boolean activeUserPersonActive,
            String userStatus,
            long authorizationVersion,
            Map<String, Long> rolePermissionVersions
    ) {
    }
}
