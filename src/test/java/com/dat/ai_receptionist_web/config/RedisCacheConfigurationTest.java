package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.util.CacheKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisCacheConfigurationTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void jsonSerializer_roundTripsCachePayload() {
        RedisSerializer<Object> serializer = new RedisConfig().redisValueSerializer();
        CachePayload expectedItem = new CachePayload(UUID.randomUUID(), LocalDate.of(2026, 8, 2));

        Object deserialized = serializer.deserialize(serializer.serialize(List.of(expectedItem)));

        assertThat(deserialized).isInstanceOf(List.class);
        assertThat((List<?>) deserialized)
                .hasSize(1)
                .first()
                .isInstanceOf(CachePayload.class);
        assertThat(((CachePayload) ((List<?>) deserialized).getFirst()).assignmentId())
                .isEqualTo(expectedItem.assignmentId());
    }

    @Test
    void jsonSerializer_rejectsDisallowedPolymorphicType() {
        RedisSerializer<Object> serializer = new RedisConfig().redisValueSerializer();
        byte[] maliciousPayload = "[\"javax.script.SimpleScriptContext\",{}]".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> serializer.deserialize(maliciousPayload))
                .isInstanceOf(SerializationException.class);
    }

    @Test
    void cacheConfiguration_usesVersionedGlobalPrefix() {
        RedisConfig config = new RedisConfig();
        RedisCacheConfiguration cacheConfig = config.cacheConfiguration(config.redisValueSerializer());

        assertThat(cacheConfig.getKeyPrefixFor("roleList")).isEqualTo("default:v1:c:roleList:");
    }

    @Test
    void withJitter_staysWithinZeroToTenPercentBand() {
        Duration base = Duration.ofHours(1);
        Duration max = base.plusMillis(base.toMillis() / 10L);

        for (int i = 0; i < 50; i++) {
            Duration jittered = CacheTtlConfig.withJitter(base);
            assertThat(jittered).isBetween(base, max);
        }
    }

    @Test
    void cacheKeys_failClosedWithoutTenantAndFormatNewKeys() {
        assertThatThrownBy(CacheKeys::tenantPrefix)
                .isInstanceOf(IllegalStateException.class);

        assertThat(CacheKeys.globalPageable(PageRequest.of(0, 20)))
                .isEqualTo("global:page:0:size:20:sort:unsorted");

        String hash = CacheKeys.hash("abc", 123, null);
        assertThat(hash).hasSize(32);
        assertThat(CacheKeys.businessToday()).isNotNull();

        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        assertThat(CacheKeys.tenantPrefix()).isEqualTo("tenant:" + tenantId);
        assertThat(CacheKeys.epochKey(tenantId, CacheDomain.RBAC, 4L, "list", hash))
                .isEqualTo("tenant:" + tenantId + ":rbac:e4:list:" + hash);
        assertThat(CacheKeys.epochKey(tenantId, CacheDomain.RBAC, TenantCacheEpoch.UNAVAILABLE_EPOCH, "list", hash))
                .isEqualTo("tenant:" + tenantId + ":rbac:" + TenantCacheEpoch.UNAVAILABLE_TOKEN + ":list:" + hash);
        assertThat(CacheKeys.detailKey(tenantId, CacheDomain.COURSE, 42))
                .isEqualTo("tenant:" + tenantId + ":course:id:42");
    }

    record CachePayload(UUID assignmentId, LocalDate assignedDate) {
    }

    @Test
    void cacheableMethod_queriesRepositoryOnce_thenServesCacheHit() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(CachingTestConfiguration.class)) {
            ProbeRepository repository = context.getBean(ProbeRepository.class);
            ProbeService service = context.getBean(ProbeService.class);
            UUID coachId = UUID.randomUUID();

            assertThat(service.findCoachAssignments(coachId)).isEqualTo("assignment-" + coachId);
            assertThat(repository.calls).isOne();

            assertThat(service.findCoachAssignments(coachId)).isEqualTo("assignment-" + coachId);
            assertThat(repository.calls).isOne();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableCaching
    static class CachingTestConfiguration {
        @Bean(name = "redisCacheManager")
        CacheManager redisCacheManager() {
            return new ConcurrentMapCacheManager("coachAssignments");
        }

        @Bean
        ProbeRepository probeRepository() {
            return new ProbeRepository();
        }

        @Bean
        ProbeService probeService(ProbeRepository repository) {
            return new ProbeService(repository);
        }
    }

    static class ProbeRepository {
        private int calls;

        String findByCoachId(UUID coachId) {
            calls++;
            return "assignment-" + coachId;
        }
    }

    static class ProbeService {
        private final ProbeRepository repository;

        ProbeService(ProbeRepository repository) {
            this.repository = repository;
        }

        @Cacheable(value = "coachAssignments", key = "#coachId", cacheManager = "redisCacheManager")
        public String findCoachAssignments(UUID coachId) {
            return repository.findByCoachId(coachId);
        }
    }
}
