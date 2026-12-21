package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Manages monotonic per-tenant and global cache epoch counters in Redis:
 * <ul>
 *     <li>Tenant key: {@code {env}:v{N}:ep:{tenantId}:{domain}}</li>
 *     <li>Global key: {@code {env}:v{N}:ep:global:{domain}}</li>
 * </ul>
 * When Redis is unreachable or the circuit breaker is open, reads return
 * {@link #UNAVAILABLE_EPOCH} ({@code -1L}) / {@link #UNAVAILABLE_TOKEN} ({@code "e-1"})
 * so callers bypass cache instead of colliding with stale epoch {@code 0}.
 * Missing keys are initialized to {@link System#currentTimeMillis()} so flushes/failovers
 * never reset epochs back to {@code 0}/{@code 1}.
 */
@Component("cacheEpoch")
@Slf4j
public class TenantCacheEpoch {
    public static final long UNAVAILABLE_EPOCH = -1L;
    public static final String UNAVAILABLE_TOKEN = "~unavail~";

    static final Duration EPOCH_TTL = Duration.ofDays(30);
    private static final String EPOCH_TTL_SECONDS = String.valueOf(EPOCH_TTL.toSeconds());

    private static final DefaultRedisScript<Long> INCREMENT_OR_INIT_SCRIPT = createIncrementOrInitScript();

    private final StringRedisTemplate redisTemplate;
    private final String env;
    private final int schemaVersion;

    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;

    @Autowired(required = false)
    private DirtyDomainTracker dirtyDomainTracker;

    public void setDirtyDomainTracker(DirtyDomainTracker dirtyDomainTracker) {
        this.dirtyDomainTracker = dirtyDomainTracker;
    }

    public TenantCacheEpoch(
            StringRedisTemplate redisTemplate,
            @Value("${app.cache.env:default}") String env,
            @Value("${app.cache.schema-version:1}") int schemaVersion
    ) {
        this.redisTemplate = redisTemplate;
        this.env = env == null || env.isBlank() ? "default" : env.trim();
        this.schemaVersion = schemaVersion;
    }

    private static DefaultRedisScript<Long> createIncrementOrInitScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText(
                "if redis.call('EXISTS', KEYS[1]) == 1 then " +
                "local v = redis.call('INCR', KEYS[1]); " +
                "redis.call('EXPIRE', KEYS[1], ARGV[2]); " +
                "return v; " +
                "else " +
                "redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2]); " +
                "return tonumber(ARGV[1]); " +
                "end"
        );
        return script;
    }

    public long currentEpoch(CacheDomain domain) {
        return currentEpoch(TenantContext.requireTenantId(), domain);
    }

    public long currentEpoch(UUID tenantId, CacheDomain domain) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(domain, "domain must not be null");
        if (dirtyDomainTracker != null && dirtyDomainTracker.isDirty(tenantId, domain)) {
            return UNAVAILABLE_EPOCH;
        }
        return readEpoch(tenantEpochKey(tenantId, domain));
    }

    public long currentGlobalEpoch(CacheDomain domain) {
        Objects.requireNonNull(domain, "domain must not be null");
        if (dirtyDomainTracker != null && dirtyDomainTracker.isGlobalDirty(domain)) {
            return UNAVAILABLE_EPOCH;
        }
        return readEpoch(globalEpochKey(domain));
    }

    public String compositeGlobalEpoch(CacheDomain... domains) {
        return compositeEpochWithGlobal(null, null, domains);
    }

    public String compositeEpoch(CacheDomain... domains) {
        return compositeEpoch(TenantContext.requireTenantId(), domains);
    }

    public String compositeEpoch(UUID tenantId, CacheDomain... domains) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        return compositeEpochWithGlobal(tenantId, domains, null);
    }

    public String compositeEpochWithGlobal(UUID tenantId, CacheDomain[] tenantDomains, CacheDomain[] globalDomains) {
        List<String> keys = new ArrayList<>();
        if (tenantDomains != null && tenantDomains.length > 0) {
            Objects.requireNonNull(tenantId, "tenantId must not be null");
            for (CacheDomain domain : tenantDomains) {
                if (domain != null) {
                    if (dirtyDomainTracker != null && dirtyDomainTracker.isDirty(tenantId, domain)) {
                        return UNAVAILABLE_TOKEN;
                    }
                    keys.add(tenantEpochKey(tenantId, domain));
                }
            }
        }
        if (globalDomains != null && globalDomains.length > 0) {
            for (CacheDomain domain : globalDomains) {
                if (domain != null) {
                    if (dirtyDomainTracker != null && dirtyDomainTracker.isGlobalDirty(domain)) {
                        return UNAVAILABLE_TOKEN;
                    }
                    keys.add(globalEpochKey(domain));
                }
            }
        }
        if (keys.isEmpty()) {
            return "";
        }
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            return UNAVAILABLE_TOKEN;
        }
        try {
            List<String> values = redisTemplate.opsForValue().multiGet(keys);
            recordSuccess();
            StringBuilder sb = new StringBuilder("e");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    sb.append('-');
                }
                String raw = (values != null && i < values.size()) ? values.get(i) : null;
                long epochVal;
                if (raw == null || raw.isBlank()) {
                    epochVal = initMissingEpoch(keys.get(i));
                    if (epochVal == UNAVAILABLE_EPOCH) {
                        return UNAVAILABLE_TOKEN;
                    }
                } else {
                    epochVal = Long.parseLong(raw.trim());
                }
                sb.append(epochVal);
            }
            return sb.toString();
        } catch (RuntimeException ex) {
            recordFailure();
            log.warn("Failed to read composite cache epochs keys={}; bypassing cache: {}", keys, ex.getMessage());
            return UNAVAILABLE_TOKEN;
        }
    }

    public long bump(UUID tenantId, CacheDomain domain) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(domain, "domain must not be null");
        return incrementEpoch(tenantEpochKey(tenantId, domain));
    }

    public long bumpGlobal(CacheDomain domain) {
        Objects.requireNonNull(domain, "domain must not be null");
        return incrementEpoch(globalEpochKey(domain));
    }

    public String tenantEpochKey(UUID tenantId, CacheDomain domain) {
        return "%s:v%d:ep:%s:%s".formatted(env, schemaVersion, tenantId, domain.key());
    }

    public String globalEpochKey(CacheDomain domain) {
        return "%s:v%d:ep:global:%s".formatted(env, schemaVersion, domain.key());
    }

    private long readEpoch(String key) {
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            return UNAVAILABLE_EPOCH;
        }
        try {
            String value = redisTemplate.opsForValue().get(key);
            recordSuccess();
            if (value == null || value.isBlank()) {
                return initMissingEpoch(key);
            }
            return Long.parseLong(value.trim());
        } catch (RuntimeException ex) {
            recordFailure();
            log.warn("Failed to read cache epoch key={}; returning unavailable sentinel: {}", key, ex.getMessage());
            return UNAVAILABLE_EPOCH;
        }
    }

    private long initMissingEpoch(String key) {
        long nowMs = System.currentTimeMillis();
        String seed = String.valueOf(nowMs);
        Boolean created = redisTemplate.opsForValue().setIfAbsent(key, seed, EPOCH_TTL);
        if (Boolean.TRUE.equals(created)) {
            return nowMs;
        }
        String reread = redisTemplate.opsForValue().get(key);
        if (reread == null || reread.isBlank()) {
            return UNAVAILABLE_EPOCH;
        }
        return Long.parseLong(reread.trim());
    }

    private long incrementEpoch(String key) {
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            throw new IllegalStateException("Redis circuit breaker is open; skipping cache epoch bump for key=" + key);
        }
        try {
            String seed = String.valueOf(System.currentTimeMillis());
            Long next = redisTemplate.execute(
                    INCREMENT_OR_INIT_SCRIPT,
                    List.of(key),
                    seed,
                    EPOCH_TTL_SECONDS
            );
            if (next == null) {
                throw new IllegalStateException("Redis epoch bump script returned null for cache epoch key=" + key);
            }
            recordSuccess();
            return next;
        } catch (RuntimeException ex) {
            recordFailure();
            throw ex;
        }
    }

    private void recordSuccess() {
        if (circuitBreaker != null) {
            circuitBreaker.recordSuccess();
        }
    }

    private void recordFailure() {
        if (circuitBreaker != null) {
            circuitBreaker.recordFailure();
        }
    }
}
