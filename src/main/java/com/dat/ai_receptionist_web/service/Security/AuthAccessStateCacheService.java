package com.dat.ai_receptionist_web.service.Security;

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
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
    static final String SESSION_VERSION_PREFIX = "auth:session-ver:";
    static final String USER_VERSION_PREFIX = "auth:user-ver:";
    private static final Duration USER_SESSIONS_TTL = Duration.ofDays(1);

    private static final DefaultRedisScript<Long> PUT_IF_NOT_REVOKED_SCRIPT = createPutIfNotRevokedScript();
    private static final DefaultRedisScript<Long> PUT_IF_FRESH_SCRIPT = createPutIfFreshScript();
    private static final DefaultRedisScript<Long> INCREMENT_OR_INIT_SCRIPT = createIncrementOrInitScript();

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private CacheMetrics cacheMetrics;

    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;

    @Autowired(required = false)
    private ObjectProvider<ProjectionOutboxService> projectionOutboxServiceProvider;

    @Value("${app.cache.auth-access-state-ttl:5m}")
    private Duration maxCacheTtl = Duration.ofMinutes(5);
    @Value("${app.cache.env:default}")
    private String cacheEnv = "default";
    @Value("${app.cache.schema-version:1}")
    private int schemaVersion = 1;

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

    private static DefaultRedisScript<Long> createPutIfFreshScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText(
                "if redis.call('EXISTS', KEYS[2]) == 1 then return 0; end; " +
                "local sv = redis.call('GET', KEYS[4]) or '0'; " +
                "local uv = redis.call('GET', KEYS[5]) or '0'; " +
                "if sv ~= ARGV[5] or uv ~= ARGV[6] then return 0; end; " +
                "redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2]); " +
                "redis.call('SADD', KEYS[3], ARGV[3]); " +
                "redis.call('EXPIRE', KEYS[3], ARGV[4]); " +
                "return 1;"
        );
        return script;
    }

    private static DefaultRedisScript<Long> createIncrementOrInitScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText(
                "if redis.call('EXISTS', KEYS[1]) == 1 then " +
                "local v = redis.call('INCR', KEYS[1]); " +
                "redis.call('PEXPIRE', KEYS[1], ARGV[2]); " +
                "return v; " +
                "else " +
                "redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2]); " +
                "return tonumber(ARGV[1]); " +
                "end"
        );
        return script;
    }

    public WriteToken captureWriteToken(UUID sessionId, UUID userId) {
        if (sessionId == null || userId == null) {
            return null;
        }
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            return null;
        }
        try {
            List<String> values = redisTemplate.opsForValue().multiGet(
                    List.of(sessionVersionKey(sessionId), userVersionKey(userId)));
            recordCircuitSuccess();
            String sessionVer = (values != null && values.size() > 0 && values.get(0) != null && !values.get(0).isBlank())
                    ? values.get(0).trim() : "0";
            String userVer = (values != null && values.size() > 1 && values.get(1) != null && !values.get(1).isBlank())
                    ? values.get(1).trim() : "0";
            return new WriteToken(sessionVer, userVer);
        } catch (Exception ex) {
            recordCircuitFailure();
            recordError("capture_token");
            log.warn("Failed to capture auth access state version token for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
            return null;
        }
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
        put(sessionId, userId, state, null);
    }

    public void put(UUID sessionId, UUID userId, CachedAccessState state, WriteToken writeToken) {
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
            if (writeToken != null) {
                List<String> keys = List.of(
                        stateKey(sessionId, userId),
                        revokedKey(sessionId),
                        userSessionsKey(userId),
                        sessionVersionKey(sessionId),
                        userVersionKey(userId)
                );
                redisTemplate.execute(
                        PUT_IF_FRESH_SCRIPT,
                        keys,
                        json,
                        String.valueOf(Math.max(1L, ttl.toMillis())),
                        sessionId.toString(),
                        String.valueOf(USER_SESSIONS_TTL.toSeconds()),
                        writeToken.sessionVersion(),
                        writeToken.userVersion()
                );
            } else {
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
            }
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
        boolean durable = insertDurableAuthRevokeEvent(capturedTenantId, sessionId, userId, revoked);
        TransactionAfterCommitExecutor.afterSuccessfulCommit(
                () -> evictSessionNow(sessionId, userId, revoked, capturedTenantId, durable));
    }

    public void evictUserSessionsAfterCommit(UUID userId) {
        if (userId == null) {
            return;
        }
        UUID capturedTenantId = TenantContext.getTenantIdOrNull();
        boolean durable = insertDurableAuthRevokeEvent(capturedTenantId, null, userId, false);
        TransactionAfterCommitExecutor.afterSuccessfulCommit(
                () -> evictUserSessionsNow(userId, capturedTenantId, durable));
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
            bumpInvalidationVersion(sessionVersionKey(sessionId));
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
            bumpInvalidationVersion(userVersionKey(userId));
            Set<String> sessionIds = redisTemplate.opsForSet().members(sessionsKey);
            List<String> keysToDelete = new ArrayList<>();
            keysToDelete.add(sessionsKey);
            if (sessionIds != null) {
                for (String rawSessionId : sessionIds) {
                    if (rawSessionId != null && !rawSessionId.isBlank()) {
                        keysToDelete.add(keyNamespacePrefix() + ACCESS_STATE_PREFIX + rawSessionId + ":" + userId);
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

    private void bumpInvalidationVersion(String versionKey) {
        String seed = String.valueOf(System.currentTimeMillis());
        Duration versionTtl = effectiveMaxCacheTtl().multipliedBy(2);
        String ttlMillis = String.valueOf(Math.max(1L, versionTtl.toMillis()));
        redisTemplate.execute(INCREMENT_OR_INIT_SCRIPT, List.of(versionKey), seed, ttlMillis);
    }

    void evictSessionNow(UUID sessionId, UUID userId, boolean revoked, UUID tenantId) {
        evictSessionNow(sessionId, userId, revoked, tenantId, false);
    }

    private void evictSessionNow(UUID sessionId, UUID userId, boolean revoked, UUID tenantId, boolean alreadyDurable) {
        try {
            evictSessionForRetry(sessionId, userId, revoked);
        } catch (Exception ex) {
            log.warn("Failed to evict auth access state from Redis for session={} user={} revoked={}: {}",
                    sessionId, userId, revoked, ex.getMessage());
            if (!alreadyDurable) {
                enqueueAuthRevokeRetry(tenantId, sessionId, userId, revoked);
            }
        }
    }

    private void evictUserSessionsNow(UUID userId, UUID tenantId, boolean alreadyDurable) {
        try {
            evictUserSessionsForRetry(userId);
        } catch (Exception ex) {
            log.warn("Failed to evict user auth access states from Redis for user={}: {}",
                    userId, ex.getMessage());
            if (!alreadyDurable) {
                enqueueAuthRevokeRetry(tenantId, null, userId, false);
            }
        }
    }

    private boolean insertDurableAuthRevokeEvent(UUID tenantId, UUID sessionId, UUID userId, boolean revoked) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return false;
        }
        if (projectionOutboxServiceProvider == null) {
            return false;
        }
        ProjectionOutboxService outbox = projectionOutboxServiceProvider.getIfAvailable();
        if (outbox == null) {
            return false;
        }
        outbox.enqueueAuthRevokeInvalidationInCurrentTx(tenantId, sessionId, userId, revoked);
        return true;
    }

    private void enqueueAuthRevokeRetry(UUID tenantId, UUID sessionId, UUID userId, boolean revoked) {
        if (projectionOutboxServiceProvider == null) {
            return;
        }
        ProjectionOutboxService outbox = projectionOutboxServiceProvider.getIfAvailable();
        if (outbox == null) {
            return;
        }
        // Each retry is its own outbox event (never coalesced), so a revoked=true event can't be overwritten.
        // ProjectionOutboxService falls back to DEFAULT_TENANT_ID when tenantId is null.
        try {
            outbox.enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, revoked);
        } catch (RuntimeException ex) {
            log.error("Failed to enqueue AUTH_REVOKE outbox retry tenantId={} sessionId={} userId={} revoked={}: {}",
                    tenantId, sessionId, userId, revoked, ex.getMessage());
            if (cacheMetrics != null) {
                cacheMetrics.recordInvalidateFailure("auth_revoke_enqueue");
            }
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
        return keyNamespacePrefix() + ACCESS_STATE_PREFIX + sessionId + ":" + userId;
    }

    private String revokedKey(UUID sessionId) {
        return keyNamespacePrefix() + REVOKED_PREFIX + sessionId;
    }

    private String userSessionsKey(UUID userId) {
        return keyNamespacePrefix() + USER_SESSIONS_PREFIX + userId;
    }

    private String sessionVersionKey(UUID sessionId) {
        return keyNamespacePrefix() + SESSION_VERSION_PREFIX + sessionId;
    }

    private String userVersionKey(UUID userId) {
        return keyNamespacePrefix() + USER_VERSION_PREFIX + userId;
    }

    /**
     * All auth cache keys are namespaced by {@code {env}:v{schemaVersion}:}.
     * Note for rolling deployments: changing {@code app.cache.env} or {@code app.cache.schema-version}
     * (or upgrading from unprefixed keys) creates a separate keyspace; use blue-green cutover or drain
     * old instances to avoid mixed revocation visibility during the 5-minute TTL window.
     */
    private String keyNamespacePrefix() {
        String env = (cacheEnv == null || cacheEnv.isBlank()) ? "default" : cacheEnv.trim();
        return env + ":v" + schemaVersion + ":";
    }

    public record WriteToken(String sessionVersion, String userVersion) {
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
