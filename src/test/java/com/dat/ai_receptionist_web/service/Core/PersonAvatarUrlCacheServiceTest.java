package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.config.Supabase.SupabaseProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PersonAvatarUrlCacheServiceTest {
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private SupabaseStorageService storageService;
    private RedisCircuitBreaker circuitBreaker;
    private CacheMetrics cacheMetrics;
    private PersonAvatarUrlCacheService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        storageService = mock(SupabaseStorageService.class);
        circuitBreaker = mock(RedisCircuitBreaker.class);
        cacheMetrics = mock(CacheMetrics.class);
        SupabaseProperties properties = new SupabaseProperties();

        service = new PersonAvatarUrlCacheService(redisTemplate, storageService, properties);
        ReflectionTestUtils.setField(service, "circuitBreaker", circuitBreaker);
        ReflectionTestUtils.setField(service, "cacheMetrics", cacheMetrics);
        ReflectionTestUtils.setField(service, "cacheEnv", "prod");
        ReflectionTestUtils.setField(service, "schemaVersion", 2);

        when(circuitBreaker.allowRequest()).thenReturn(true);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void cacheKeyIncludesEnvAndSchemaVersionPrefix() {
        UUID personId = UUID.randomUUID();

        assertThat(service.cacheKey(personId)).isEqualTo("prod:v2:person:avatar-url:" + personId);
    }

    @Test
    void getManySkipsRedisWhenCircuitBreakerOpenAndRecordsMiss() {
        when(circuitBreaker.allowRequest()).thenReturn(false);

        Map<UUID, String> result = service.getMany(List.of(UUID.randomUUID()));

        assertThat(result).isEmpty();
        verify(redisTemplate, never()).opsForValue();
        verify(cacheMetrics).recordMiss(PersonAvatarUrlCacheService.CACHE_NAME);
    }

    @Test
    void getManyRecordsHitAndCircuitSuccessOnValueFound() {
        UUID personId = UUID.randomUUID();
        String key = "prod:v2:person:avatar-url:" + personId;
        when(valueOps.multiGet(List.of(key))).thenReturn(List.of("https://cdn.example/avatar.png"));

        Map<UUID, String> result = service.getMany(List.of(personId));

        assertThat(result).containsEntry(personId, "https://cdn.example/avatar.png");
        verify(circuitBreaker).recordSuccess();
        verify(cacheMetrics).recordHit(PersonAvatarUrlCacheService.CACHE_NAME);
    }

    @Test
    void getManyRecordsCircuitFailureAndErrorMetricOnRedisFailure() {
        when(valueOps.multiGet(anyList())).thenThrow(new RedisConnectionFailureException("Redis down"));

        Map<UUID, String> result = service.getMany(List.of(UUID.randomUUID()));

        assertThat(result).isEmpty();
        verify(circuitBreaker).recordFailure();
        verify(cacheMetrics).recordError(PersonAvatarUrlCacheService.CACHE_NAME, "getMany");
    }

    @Test
    void removeRecordsInvalidateFailureOnRedisError() {
        UUID personId = UUID.randomUUID();
        doThrow(new RedisConnectionFailureException("Redis down"))
                .when(redisTemplate).delete(eq("prod:v2:person:avatar-url:" + personId));

        service.remove(personId);

        verify(circuitBreaker).recordFailure();
        verify(cacheMetrics).recordInvalidateFailure(PersonAvatarUrlCacheService.CACHE_NAME);
    }

    @Test
    void putSkipsRedisWhenCircuitBreakerOpen() {
        when(circuitBreaker.allowRequest()).thenReturn(false);

        service.put(UUID.randomUUID(), "https://cdn.example/avatar.png");

        verify(valueOps, never()).set(any(), any(), any());
    }
}
