package com.dat.ai_receptionist_web.service.Projection.handler;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.DirtyDomainTracker;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.enums.Infrastructure.ProjectionType;
import com.dat.ai_receptionist_web.service.Projection.ProjectionJob;
import com.dat.ai_receptionist_web.service.Security.AuthAccessStateCacheService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/**
 * Retries failed epoch-bump cache invalidations and auth revoke evictions
 * persisted in {@code infrastructure.projection_outbox}.
 */
@Component
@Slf4j
public class CacheInvalidationProjectionHandler implements ProjectionHandler {
    private static final String AUTH_REVOKE_KEY = "AUTH_REVOKE";

    private final TenantCacheEpoch cacheEpoch;
    private final CacheMetrics cacheMetrics;
    private final ObjectProvider<AuthAccessStateCacheService> authCacheServiceProvider;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private DirtyDomainTracker dirtyDomainTracker;

    @Autowired
    public CacheInvalidationProjectionHandler(
            TenantCacheEpoch cacheEpoch,
            CacheMetrics cacheMetrics,
            ObjectProvider<AuthAccessStateCacheService> authCacheServiceProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        this.cacheEpoch = cacheEpoch;
        this.cacheMetrics = cacheMetrics;
        this.authCacheServiceProvider = authCacheServiceProvider;
        ObjectMapper provided = objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable();
        this.objectMapper = provided != null ? provided : new ObjectMapper();
    }

    public CacheInvalidationProjectionHandler(TenantCacheEpoch cacheEpoch, CacheMetrics cacheMetrics) {
        this(cacheEpoch, cacheMetrics, null, null);
    }

    public void setDirtyDomainTracker(DirtyDomainTracker dirtyDomainTracker) {
        this.dirtyDomainTracker = dirtyDomainTracker;
    }

    @Override
    public ProjectionType supports() {
        return ProjectionType.CACHE_INVALIDATION;
    }

    @Override
    public void process(ProjectionJob job) {
        String key = job.aggregateKey();
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Missing cache domain for projection job id=" + job.id());
        }
        String normalizedKey = key.trim().toUpperCase(Locale.ROOT);
        JsonNode payloadNode = parsePayload(job.payload(), job.id());
        String payloadType = payloadNode.hasNonNull("type") ? payloadNode.get("type").asText() : null;
        if (AUTH_REVOKE_KEY.equals(normalizedKey) || AUTH_REVOKE_KEY.equalsIgnoreCase(payloadType)) {
            processAuthRevoke(job, payloadNode);
            return;
        }
        CacheDomain domain = CacheDomain.valueOf(normalizedKey);
        boolean global = payloadNode.path("global").asBoolean(false);
        try {
            if (global) {
                cacheEpoch.bumpGlobal(domain);
                if (dirtyDomainTracker != null) {
                    dirtyDomainTracker.clearGlobal(domain);
                }
            } else {
                cacheEpoch.bump(job.tenantId(), domain);
                if (dirtyDomainTracker != null) {
                    dirtyDomainTracker.clear(job.tenantId(), domain);
                }
            }
            cacheMetrics.recordInvalidateSuccess(domain.name());
        } catch (RuntimeException ex) {
            cacheMetrics.recordInvalidateFailure(domain.name());
            log.warn("Retryable cache invalidation failed jobId={} tenantId={} domain={} global={}: {}",
                    job.id(), job.tenantId(), domain, global, ex.getMessage());
            throw ex;
        }
    }

    private void processAuthRevoke(ProjectionJob job, JsonNode payloadNode) {
        AuthAccessStateCacheService authCache = authCacheServiceProvider == null
                ? null
                : authCacheServiceProvider.getIfAvailable();
        if (authCache == null) {
            throw new IllegalStateException("AuthAccessStateCacheService unavailable for AUTH_REVOKE job id=" + job.id());
        }
        UUID sessionId = readUuid(payloadNode, "sessionId");
        UUID userId = readUuid(payloadNode, "userId");
        boolean revoked = !payloadNode.has("revoked") || payloadNode.get("revoked").asBoolean(true);
        try {
            if (sessionId != null && userId != null) {
                authCache.evictSessionForRetry(sessionId, userId, revoked);
            } else if (userId != null) {
                authCache.evictUserSessionsForRetry(userId);
            } else {
                throw new IllegalArgumentException("AUTH_REVOKE job missing sessionId/userId job id=" + job.id());
            }
            cacheMetrics.recordInvalidateSuccess(AUTH_REVOKE_KEY);
        } catch (RuntimeException ex) {
            cacheMetrics.recordInvalidateFailure(AUTH_REVOKE_KEY);
            log.warn("Retryable AUTH_REVOKE invalidation failed jobId={} sessionId={} userId={} revoked={}: {}",
                    job.id(), sessionId, userId, revoked, ex.getMessage());
            throw ex;
        }
    }

    private JsonNode parsePayload(String payload, long jobId) {
        if (payload == null || payload.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(payload);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Invalid JSON payload for cache invalidation job id=" + jobId, ex);
        }
    }

    private static UUID readUuid(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        String raw = node.get(field).asText();
        return (raw == null || raw.isBlank()) ? null : UUID.fromString(raw.trim());
    }
}
