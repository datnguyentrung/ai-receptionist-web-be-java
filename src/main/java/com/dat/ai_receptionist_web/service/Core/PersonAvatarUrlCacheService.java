package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PersonAvatarUrlCacheService {
    static final String CACHE_NAME = "personAvatarUrl";
    private static final String AVATAR_URL_KEY_PREFIX = "person:avatar-url:";

    private final StringRedisTemplate redisTemplate;
    private final SupabaseStorageService supabaseStorageService;
    private final com.dat.ai_receptionist_web.config.Supabase.SupabaseProperties supabaseProperties;

    @Autowired(required = false)
    private RedisCircuitBreaker circuitBreaker;
    @Autowired(required = false)
    private CacheMetrics cacheMetrics;
    @Value("${app.cache.env:default}")
    private String cacheEnv = "default";
    @Value("${app.cache.schema-version:1}")
    private int schemaVersion = 1;

    public void putFromFaceImagePath(UUID personId, String faceImagePath) {
        if (personId == null) {
            return;
        }
        String avatarUrl = supabaseStorageService.createSignedUrl(faceImagePath);
        if (!StringUtils.hasText(avatarUrl)) {
            remove(personId);
            return;
        }
        put(personId, avatarUrl);
    }

    public void putFromFaceImagePaths(Map<UUID, String> faceImagePaths) {
        putFromFaceImagePathsInternal(faceImagePaths);
    }

    public String startRebuild() {
        return UUID.randomUUID().toString();
    }

    public void appendRebuildBatch(String generation, Map<UUID, String> faceImagePaths) {
        putFromFaceImagePathsInternal(faceImagePaths);
    }

    public void completeRebuild(String generation) {
        // Signed URLs expire individually, so rebuild batches are written directly with per-key TTL.
    }

    public void abortRebuild(String generation) {
        // No staging key is used for signed URL rebuilds.
    }

    public void put(UUID personId, String avatarUrl) {
        if (personId == null || !allowRedis()) {
            return;
        }
        try {
            if (StringUtils.hasText(avatarUrl)) {
                redisTemplate.opsForValue().set(cacheKey(personId), avatarUrl, cacheTtl());
            } else {
                redisTemplate.delete(cacheKey(personId));
            }
            recordRedisSuccess();
        } catch (RedisConnectionFailureException exception) {
            recordRedisFailure();
            recordError("put");
            log.warn("PERSON_AVATAR_CACHE_PUT_UNAVAILABLE personId={}", personId, exception);
        } catch (DataAccessException exception) {
            recordRedisFailure();
            recordError("put");
            log.warn("PERSON_AVATAR_CACHE_PUT_FAILED personId={}", personId, exception);
        }
    }

    public void remove(UUID personId) {
        if (personId == null || !allowRedis()) {
            return;
        }
        try {
            redisTemplate.delete(cacheKey(personId));
            recordRedisSuccess();
            recordInvalidateSuccess();
        } catch (RedisConnectionFailureException exception) {
            recordRedisFailure();
            recordInvalidateFailure();
            log.warn("PERSON_AVATAR_CACHE_REMOVE_UNAVAILABLE personId={}", personId, exception);
        } catch (DataAccessException exception) {
            recordRedisFailure();
            recordInvalidateFailure();
            log.warn("PERSON_AVATAR_CACHE_REMOVE_FAILED personId={}", personId, exception);
        }
    }

    public Map<UUID, String> getMany(Collection<UUID> personIds) {
        Set<UUID> uniquePersonIds = new LinkedHashSet<>();
        for (UUID personId : personIds) {
            if (personId != null) {
                uniquePersonIds.add(personId);
            }
        }
        if (uniquePersonIds.isEmpty()) {
            return Map.of();
        }
        if (!allowRedis()) {
            recordMiss();
            return Map.of();
        }

        List<String> keys = uniquePersonIds.stream()
                .map(this::cacheKey)
                .toList();
        try {
            List<String> values = redisTemplate.opsForValue().multiGet(keys);
            recordRedisSuccess();
            Map<UUID, String> avatarUrls = HashMap.newHashMap(uniquePersonIds.size());
            int index = 0;
            for (UUID personId : uniquePersonIds) {
                String value = values == null ? null : values.get(index);
                if (StringUtils.hasText(value)) {
                    avatarUrls.put(personId, value);
                }
                index++;
            }
            if (avatarUrls.isEmpty()) {
                recordMiss();
            } else {
                recordHit();
            }
            return avatarUrls;
        } catch (RedisConnectionFailureException exception) {
            recordRedisFailure();
            recordError("getMany");
            log.warn("PERSON_AVATAR_CACHE_READ_UNAVAILABLE count={}", uniquePersonIds.size(), exception);
            return Map.of();
        } catch (DataAccessException exception) {
            recordRedisFailure();
            recordError("getMany");
            log.warn("PERSON_AVATAR_CACHE_READ_FAILED count={}", uniquePersonIds.size(), exception);
            return Map.of();
        }
    }

    private void putFromFaceImagePathsInternal(Map<UUID, String> faceImagePaths) {
        if (faceImagePaths.isEmpty() || !allowRedis()) {
            return;
        }
        try {
            for (Map.Entry<UUID, String> entry : faceImagePaths.entrySet()) {
                UUID personId = entry.getKey();
                if (personId == null) {
                    continue;
                }
                String avatarUrl = supabaseStorageService.createSignedUrl(entry.getValue());
                if (StringUtils.hasText(avatarUrl)) {
                    redisTemplate.opsForValue().set(cacheKey(personId), avatarUrl, cacheTtl());
                } else {
                    redisTemplate.delete(cacheKey(personId));
                }
            }
            recordRedisSuccess();
        } catch (RedisConnectionFailureException exception) {
            recordRedisFailure();
            recordError("putBatch");
            log.warn("PERSON_AVATAR_CACHE_BATCH_PUT_UNAVAILABLE count={}", faceImagePaths.size(), exception);
        } catch (DataAccessException exception) {
            recordRedisFailure();
            recordError("putBatch");
            log.warn("PERSON_AVATAR_CACHE_BATCH_PUT_FAILED count={}", faceImagePaths.size(), exception);
        }
    }

    String cacheKey(UUID personId) {
        String env = (cacheEnv == null || cacheEnv.isBlank()) ? "default" : cacheEnv;
        return env + ":v" + schemaVersion + ":" + AVATAR_URL_KEY_PREFIX + personId;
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

    private Duration cacheTtl() {
        long signedTtlSeconds = Math.max(1L, supabaseProperties.getStorage().getSignedUrlTtlSeconds());
        long safetyWindow = Math.min(300L, Math.max(1L, signedTtlSeconds / 10L));
        return Duration.ofSeconds(Math.max(1L, signedTtlSeconds - safetyWindow));
    }
}
