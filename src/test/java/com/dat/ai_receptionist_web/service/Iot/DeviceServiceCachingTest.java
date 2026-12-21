package com.dat.ai_receptionist_web.service.Iot;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.CachedLoader;
import com.dat.ai_receptionist_web.cache.LocalSingleFlight;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Iot.ManagedDevice;
import com.dat.ai_receptionist_web.dto.Iot.DeviceDTO;
import com.dat.ai_receptionist_web.repository.Iot.DeviceEventRepository;
import com.dat.ai_receptionist_web.repository.Iot.ManagedDeviceRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeviceServiceCachingTest {

    private final UUID tenantId = UUID.randomUUID();
    private ManagedDeviceRepository devices;
    private DeviceEventRepository events;
    private CacheManager cacheManager;
    private TenantCacheEpoch cacheEpoch;
    private CacheFeatureFlags featureFlags;
    private CacheInvalidator cacheInvalidator;
    private DeviceService service;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(tenantId);
        devices = mock(ManagedDeviceRepository.class);
        events = mock(DeviceEventRepository.class);
        cacheManager = new ConcurrentMapCacheManager("deviceSummary");
        cacheEpoch = mock(TenantCacheEpoch.class);
        featureFlags = mock(CacheFeatureFlags.class);
        cacheInvalidator = mock(CacheInvalidator.class);

        when(cacheEpoch.compositeEpoch(tenantId, CacheDomain.DEVICE)).thenReturn("e1");
        when(featureFlags.isEnabled("analytics")).thenReturn(true);

        service = new DeviceService(
                devices,
                events,
                mock(PasswordEncoder.class),
                mock(NotificationEngine.class),
                mock(NotificationRepository.class),
                mock(NotificationRecipientRepository.class),
                new ObjectMapper()
        );
        CachedLoader cachedLoader = new CachedLoader(cacheManager, featureFlags, new LocalSingleFlight(), mock(CacheMetrics.class));
        ReflectionTestUtils.setField(service, "cachedLoader", cachedLoader);
        ReflectionTestUtils.setField(service, "cacheEpoch", cacheEpoch);
        ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void summary_isCachedWithinSameEpoch() {
        ManagedDevice d1 = ManagedDevice.builder()
                .deviceId(UUID.randomUUID())
                .deviceCode("kiosk-1")
                .deviceType("KIOSK")
                .lifecycleStatus("ACTIVE")
                .lastHealth("HEALTHY")
                .lastSeenAt(LocalDateTime.now())
                .build();
        when(devices.findAll()).thenReturn(List.of(d1));

        Map<String, Long> first = service.summary();
        Map<String, Long> second = service.summary();

        assertThat(first).containsEntry("total", 1L).containsEntry("online", 1L);
        assertThat(second).isEqualTo(first);
        verify(devices, times(1)).findAll();
    }

    @Test
    void summary_bypassesCacheWhenEpochUnavailable() {
        when(cacheEpoch.compositeEpoch(tenantId, CacheDomain.DEVICE)).thenReturn(TenantCacheEpoch.UNAVAILABLE_TOKEN);
        when(devices.findAll()).thenReturn(List.of());

        service.summary();
        service.summary();

        verify(devices, times(2)).findAll();
    }

    @Test
    void heartbeat_doesNotBumpDeviceCacheEpoch() {
        ManagedDevice d = ManagedDevice.builder()
                .deviceId(UUID.randomUUID())
                .deviceCode("kiosk-hb")
                .deviceType("KIOSK")
                .lifecycleStatus("ACTIVE")
                .lastHealth("HEALTHY")
                .lastSeenAt(LocalDateTime.now().minusSeconds(30))
                .build();
        when(devices.findByDeviceCode("kiosk-hb")).thenReturn(Optional.of(d));
        when(events.findOpenAlert(d.getDeviceId(), "DEVICE_OFFLINE")).thenReturn(Optional.empty());

        service.heartbeat(new DeviceDTO.Heartbeat(
                "kiosk-hb",
                LocalDateTime.now(),
                "1.0",
                "1.0",
                1,
                "HEALTHY",
                null,
                "{}"
        ));

        verify(cacheInvalidator, never()).bumpCurrentTenantEpochAfterCommit(CacheDomain.DEVICE);
        verify(cacheInvalidator, never()).bumpEpochAfterCommit(tenantId, CacheDomain.DEVICE);
    }
}
