package com.dat.ai_receptionist_web.cache;

import com.dat.ai_receptionist_web.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class TenantCacheEpochTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private TenantCacheEpoch epoch;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        epoch = new TenantCacheEpoch(redisTemplate, "prod", 2);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void currentEpoch_formatsTenantKeyAndParsesValue() {
        UUID tenantId = UUID.randomUUID();
        String expectedKey = "prod:v2:ep:" + tenantId + ":rbac";
        when(valueOps.get(expectedKey)).thenReturn("7");

        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(7L);
    }

    @Test
    void currentEpoch_usesTenantContextAndFailsClosedWhenMissing() {
        assertThatThrownBy(() -> epoch.currentEpoch(CacheDomain.RBAC))
                .isInstanceOf(IllegalStateException.class);

        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        when(valueOps.get("prod:v2:ep:" + tenantId + ":person")).thenReturn("3");

        assertThat(epoch.currentEpoch(CacheDomain.PERSON)).isEqualTo(3L);
    }

    @Test
    void currentEpoch_returnsUnavailableOnRedisError_andInitializesMissingKeyToTimestamp() {
        UUID tenantId = UUID.randomUUID();
        String key = "prod:v2:ep:" + tenantId + ":course";
        when(valueOps.get(key)).thenReturn(null);
        when(valueOps.setIfAbsent(eq(key), anyString(), eq(Duration.ofDays(30)))).thenReturn(true);
        long initialized = epoch.currentEpoch(tenantId, CacheDomain.COURSE);
        assertThat(initialized).isGreaterThan(1_000_000_000_000L);

        when(valueOps.get(key)).thenThrow(new RuntimeException("connection timeout"));
        assertThat(epoch.currentEpoch(tenantId, CacheDomain.COURSE)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
    }

    @Test
    void compositeEpochWithGlobal_usesSingleMultiGetAndReturnsUnavailableOnError() {
        UUID tenantId = UUID.randomUUID();
        String tKey = "prod:v2:ep:" + tenantId + ":rbac";
        String gKey = "prod:v2:ep:global:permission";
        when(valueOps.multiGet(List.of(tKey, gKey))).thenReturn(List.of("11", "22"));

        assertThat(epoch.compositeEpochWithGlobal(
                tenantId,
                new CacheDomain[]{CacheDomain.RBAC},
                new CacheDomain[]{CacheDomain.PERMISSION}
        )).isEqualTo("e11-22");
        verify(valueOps, times(1)).multiGet(List.of(tKey, gKey));

        when(valueOps.multiGet(List.of(tKey, gKey))).thenThrow(new RuntimeException("down"));
        assertThat(epoch.compositeEpochWithGlobal(
                tenantId,
                new CacheDomain[]{CacheDomain.RBAC},
                new CacheDomain[]{CacheDomain.PERMISSION}
        )).isEqualTo(TenantCacheEpoch.UNAVAILABLE_TOKEN);
    }

    @Test
    void compositeGlobalEpoch_readsOnlyGlobalKeys() {
        String gKey = "prod:v2:ep:global:permission";
        when(valueOps.multiGet(List.of(gKey))).thenReturn(List.of("44"));

        assertThat(epoch.compositeGlobalEpoch(CacheDomain.PERMISSION)).isEqualTo("e44");
    }

    @Test
    void dirtyDomainTracker_shortCircuitsReadsToUnavailableSentinel() {
        UUID tenantId = UUID.randomUUID();
        DirtyDomainTracker tracker = new DirtyDomainTracker();
        tracker.markDirty(tenantId, CacheDomain.RBAC);
        tracker.markGlobalDirty(CacheDomain.PERMISSION);
        epoch.setDirtyDomainTracker(tracker);

        assertThat(epoch.currentEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
        assertThat(epoch.currentGlobalEpoch(CacheDomain.PERMISSION)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_EPOCH);
        assertThat(epoch.compositeEpoch(tenantId, CacheDomain.RBAC)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_TOKEN);
        assertThat(epoch.compositeGlobalEpoch(CacheDomain.PERMISSION)).isEqualTo(TenantCacheEpoch.UNAVAILABLE_TOKEN);
        verifyNoInteractions(valueOps);
    }

    @Test
    void currentGlobalEpoch_readsGlobalKey() {
        when(valueOps.get("prod:v2:ep:global:permission")).thenReturn("12");
        assertThat(epoch.currentGlobalEpoch(CacheDomain.PERMISSION)).isEqualTo(12L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bump_executesAtomicLuaScriptWith30DayTtl() {
        UUID tenantId = UUID.randomUUID();
        String key = "prod:v2:ep:" + tenantId + ":rbac";
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)), anyString(), eq("2592000")))
                .thenReturn(5L);

        long result = epoch.bump(tenantId, CacheDomain.RBAC);

        assertThat(result).isEqualTo(5L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bumpGlobal_executesAtomicLuaScriptWith30DayTtl() {
        String key = "prod:v2:ep:global:permission";
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)), anyString(), eq("2592000")))
                .thenReturn(9L);

        long result = epoch.bumpGlobal(CacheDomain.PERMISSION);

        assertThat(result).isEqualTo(9L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bump_throwsWhenRedisReturnsNull() {
        UUID tenantId = UUID.randomUUID();
        String key = "prod:v2:ep:" + tenantId + ":rbac";
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)), anyString(), eq("2592000")))
                .thenReturn(null);

        assertThatThrownBy(() -> epoch.bump(tenantId, CacheDomain.RBAC))
                .isInstanceOf(IllegalStateException.class);
    }
}
