package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlatformOwnerService {
    public static final String SYSTEM_ADMIN_ROLE_CODE = "SYSTEM_ADMIN";
    static final String NONE_SENTINEL = "__NONE__";
    static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final UserRepository userRepository;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;
    @Value("${app.cache.env:default}")
    private String cacheEnv = "default";
    @Value("${app.cache.schema-version:1}")
    private int schemaVersion = 1;

    public Optional<UUID> findPlatformOwnerUserId() {
        String key = cacheKey();
        if (redisTemplate != null && allowRedis()) {
            try {
                String cached = redisTemplate.opsForValue().get(key);
                recordRedisSuccess();
                if (cached != null) {
                    if (NONE_SENTINEL.equals(cached)) {
                        return Optional.empty();
                    }
                    if (!cached.isBlank()) {
                        return Optional.of(UUID.fromString(cached));
                    }
                }
            } catch (Exception ex) {
                recordRedisFailure();
                log.warn("Failed to read platform owner cache key={}: {}", key, ex.getMessage());
            }
        }

        Optional<UUID> ownerId = userRepository.findPlatformOwnerUserId();
        if (redisTemplate != null && allowRedis()) {
            try {
                redisTemplate.opsForValue().set(
                        key,
                        ownerId.map(UUID::toString).orElse(NONE_SENTINEL),
                        CACHE_TTL
                );
                recordRedisSuccess();
            } catch (Exception ex) {
                recordRedisFailure();
                log.warn("Failed to write platform owner cache key={}: {}", key, ex.getMessage());
            }
        }
        return ownerId;
    }

    public void evictPlatformOwnerCache() {
        if (redisTemplate == null || !allowRedis()) {
            return;
        }
        String key = cacheKey();
        try {
            redisTemplate.delete(key);
            recordRedisSuccess();
        } catch (Exception ex) {
            recordRedisFailure();
            log.warn("Failed to evict platform owner cache key={}: {}", key, ex.getMessage());
        }
    }

    private boolean allowRedis() {
        return circuitBreaker == null || circuitBreaker.allowRequest();
    }

    private void recordRedisSuccess() {
        if (circuitBreaker != null) {
            circuitBreaker.recordSuccess();
        }
    }

    private void recordRedisFailure() {
        if (circuitBreaker != null) {
            circuitBreaker.recordFailure();
        }
    }

    String cacheKey() {
        String env = (cacheEnv == null || cacheEnv.isBlank()) ? "default" : cacheEnv;
        return env + ":v" + schemaVersion + ":g:platform-owner:user-id";
    }

    public boolean isPlatformOwner(UUID userId) {
        if (userId == null) {
            return false;
        }
        return findPlatformOwnerUserId().map(userId::equals).orElse(false);
    }

    public boolean isCurrentUserPlatformOwner() {
        return SecurityUtil.getCurrentUserId().map(this::isPlatformOwner).orElse(false);
    }

    public void requirePlatformOwner() {
        UUID currentUserId = SecurityUtil.getCurrentUserId()
                .orElseThrow(() -> new ApiException(SecurityErrorCode.ACCESS_DENIED));
        if (!isPlatformOwner(currentUserId)) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED, "Platform owner access required");
        }
    }
}
