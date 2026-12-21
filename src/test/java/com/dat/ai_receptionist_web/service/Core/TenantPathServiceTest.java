package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.Tenant;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantPathServiceTest {

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private TenantPathCacheService tenantPathCacheService;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    private TenantPathService service;

    @BeforeEach
    void setUp() {
        service = new TenantPathService(tenantRepository, tenantPathCacheService, cacheManager);
    }

    @Test
    void normalizeAndValidate_normalizesUppercaseAndWhitespace() {
        assertThat(service.normalizeAndValidate("  TKD-Van-Quan  ")).isEqualTo("tkd-van-quan");
    }

    @Test
    void normalizeAndValidate_rejectsReservedPaths() {
        for (String reserved : new String[]{"login", "auth", "context", "api", "assets", "images"}) {
            assertThatThrownBy(() -> service.normalizeAndValidate(reserved))
                    .isInstanceOf(ApiException.class)
                    .extracting("errorCode")
                    .isEqualTo(GeneralErrorCode.INVALID_REQUEST_PARAMETER);
        }
    }

    @Test
    void normalizeAndValidate_rejectsInvalidFormat() {
        assertThatThrownBy(() -> service.normalizeAndValidate("bad_path!"))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(GeneralErrorCode.INVALID_REQUEST_PARAMETER);
    }

    @Test
    void lookupActiveByPath_returnsActiveTenant() {
        UUID tenantId = UUID.randomUUID();
        var dto = new TenantPathCacheService.PublicTenantDto(tenantId, "van-quan", "Van Quan", TenantStatus.ACTIVE);
        when(tenantPathCacheService.findActiveByNormalizedPath("van-quan")).thenReturn(dto);

        var result = service.lookupActiveByPath("  Van-Quan ");
        assertThat(result).isEqualTo(dto);
    }

    @Test
    void lookupActiveByPath_throwsNotFoundWhenMissingOrInactive() {
        when(tenantPathCacheService.findActiveByNormalizedPath("missing")).thenReturn(null);
        assertThatThrownBy(() -> service.lookupActiveByPath("missing"))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(SecurityErrorCode.TENANT_NOT_FOUND);
    }

    @Test
    void lookupActiveByPath_throwsNotFoundWhenNegativeSentinelReturned() {
        when(tenantPathCacheService.findActiveByNormalizedPath("missing"))
                .thenReturn(TenantPathCacheService.NOT_FOUND_SENTINEL);
        assertThatThrownBy(() -> service.lookupActiveByPath("missing"))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(SecurityErrorCode.TENANT_NOT_FOUND);
    }

    @Test
    void updateTenantPath_updatesAndSyncsCache() {
        UUID tenantId = UUID.randomUUID();
        Tenant tenant = Tenant.builder()
                .tenantId(tenantId)
                .code("VQ")
                .path("old-path")
                .name("Van Quan")
                .status(TenantStatus.ACTIVE)
                .build();

        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(tenantRepository.existsByPathAndTenantIdNot("new-path", tenantId)).thenReturn(false);
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cacheManager.getCache(TenantPathCacheService.CACHE_NAME)).thenReturn(cache);
        Cache activeTenants = org.mockito.Mockito.mock(Cache.class);
        when(cacheManager.getCache(TenantPathCacheService.ACTIVE_TENANT_CACHE)).thenReturn(activeTenants);

        var updated = service.updateTenantPath(tenantId, " New-Path ");

        assertThat(updated.path()).isEqualTo("new-path");
        verify(cache).evict("old-path");
        verify(cache).evict("new-path");
        verify(cache, never()).put(any(), any());
        verify(tenantPathCacheService).evictNegativeCache("old-path");
        verify(tenantPathCacheService).evictNegativeCache("new-path");
        verify(activeTenants).evict(TenantPathCacheService.ACTIVE_TENANT_KEY);
    }

    @Test
    void updateTenantPath_routesEvictionsThroughCacheInvalidatorWhenPresent() {
        CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);

        UUID tenantId = UUID.randomUUID();
        Tenant tenant = Tenant.builder()
                .tenantId(tenantId)
                .code("VQ")
                .path("old-path")
                .name("Van Quan")
                .status(TenantStatus.ACTIVE)
                .build();

        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(tenantRepository.existsByPathAndTenantIdNot("new-path", tenantId)).thenReturn(false);
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(cacheInvalidator).afterCommit(any(Runnable.class));

        service.updateTenantPath(tenantId, "new-path");

        verify(cacheInvalidator).bumpGlobalEpochAfterCommit(CacheDomain.TENANT_CFG);
        verify(tenantPathCacheService).evictNegativeCache("old-path");
        verify(tenantPathCacheService).evictNegativeCache("new-path");
    }
}
