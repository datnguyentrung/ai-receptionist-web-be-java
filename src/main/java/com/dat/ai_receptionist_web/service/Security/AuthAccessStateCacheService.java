package com.dat.ai_receptionist_web.service.Security;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthAccessStateCacheService {
    private static final String ACCESS_STATE_PREFIX = "auth:access-state:";
    private static final String USER_SESSIONS_PREFIX = "auth:user-sessions:";
    private static final Duration MAX_CACHE_TTL = Duration.ofMinutes(5);
    private static final Duration USER_SESSIONS_TTL = Duration.ofDays(1);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public Optional<CachedAccessState> get(UUID sessionId, UUID userId) {
        if (sessionId == null || userId == null) {
            return Optional.empty();
        }
        try {
            String raw = redisTemplate.opsForValue().get(stateKey(sessionId, userId));
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(raw, CachedAccessState.class));
        } catch (Exception ex) {
            log.warn("Failed to read auth access state from Redis for session={} user={}: {}",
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
        Duration ttl = untilExpiry.compareTo(MAX_CACHE_TTL) < 0 ? untilExpiry : MAX_CACHE_TTL;
        try {
            String json = objectMapper.writeValueAsString(state);
            redisTemplate.opsForValue().set(stateKey(sessionId, userId), json, ttl);
            String sessionsKey = userSessionsKey(userId);
            redisTemplate.opsForSet().add(sessionsKey, sessionId.toString());
            redisTemplate.expire(sessionsKey, USER_SESSIONS_TTL);
        } catch (Exception ex) {
            log.warn("Failed to write auth access state to Redis for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
        }
    }

    public void evictSessionAfterCommit(UUID sessionId, UUID userId) {
        if (sessionId == null || userId == null) {
            return;
        }
        runAfterCommit(() -> evictSessionNow(sessionId, userId));
    }

    public void evictUserSessionsAfterCommit(UUID userId) {
        if (userId == null) {
            return;
        }
        runAfterCommit(() -> evictUserSessionsNow(userId));
    }

    private void evictSessionNow(UUID sessionId, UUID userId) {
        try {
            redisTemplate.delete(stateKey(sessionId, userId));
            redisTemplate.opsForSet().remove(userSessionsKey(userId), sessionId.toString());
        } catch (Exception ex) {
            log.warn("Failed to evict auth access state from Redis for session={} user={}: {}",
                    sessionId, userId, ex.getMessage());
        }
    }

    private void evictUserSessionsNow(UUID userId) {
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
        } catch (Exception ex) {
            log.warn("Failed to evict user auth access states from Redis for user={}: {}",
                    userId, ex.getMessage());
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private String stateKey(UUID sessionId, UUID userId) {
        return ACCESS_STATE_PREFIX + sessionId + ":" + userId;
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
