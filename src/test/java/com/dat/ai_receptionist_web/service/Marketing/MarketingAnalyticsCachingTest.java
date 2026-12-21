package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.CachedLoader;
import com.dat.ai_receptionist_web.cache.LocalSingleFlight;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Alert;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Recruitment;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketingAnalyticsCachingTest {

    private MarketingAnalyticsRepository repository;
    private MarketingAccessService access;
    private MarketingTargetService targets;
    private MarketingContentService contents;
    private CacheManager cacheManager;
    private TenantCacheEpoch cacheEpoch;
    private CacheFeatureFlags featureFlags;
    private CachedLoader cachedLoader;
    private MarketingAnalyticsService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID viewerA = UUID.randomUUID();
    private final UUID viewerB = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        repository = mock(MarketingAnalyticsRepository.class);
        access = mock(MarketingAccessService.class);
        targets = mock(MarketingTargetService.class);
        contents = mock(MarketingContentService.class);
        cacheManager = new ConcurrentMapCacheManager("marketingAnalytics", "marketingAlerts");
        cacheEpoch = mock(TenantCacheEpoch.class);
        featureFlags = mock(CacheFeatureFlags.class);
        cachedLoader = new CachedLoader(cacheManager, featureFlags, new LocalSingleFlight(), mock(CacheMetrics.class));

        when(access.tenant()).thenReturn(tenantId);
        when(cacheEpoch.compositeEpoch(tenantId, CacheDomain.MARKETING)).thenReturn("e3");
        when(featureFlags.isEnabled("marketing")).thenReturn(true);
        when(featureFlags.isEnabled("analytics")).thenReturn(true);
        when(repository.params(any(), any(), any(), any())).thenReturn(new MapSqlParameterSource());

        service = new MarketingAnalyticsService(
                repository,
                access,
                targets,
                mock(EntityManager.class),
                contents
        );
        ReflectionTestUtils.setField(service, "cachedLoader", cachedLoader);
        ReflectionTestUtils.setField(service, "cacheEpoch", cacheEpoch);
    }

    @Test
    void viewerScopeIsolation_viewerAAndViewerBDoNotShareCacheEntries() {
        Filter filter = baseFilter(null, null);

        Recruitment recA = new Recruitment(10, 8, 5, 4, 3, 2, 1, 1, 0);
        Recruitment recB = new Recruitment(20, 15, 10, 9, 7, 5, 3, 2, 1);

        when(access.administrator()).thenReturn(false);
        when(access.actor()).thenReturn(viewerA);
        when(repository.recruitment(any())).thenReturn(recA);
        Recruitment firstA = service.recruitment(filter);
        Recruitment secondA = service.recruitment(filter);

        when(access.actor()).thenReturn(viewerB);
        when(repository.recruitment(any())).thenReturn(recB);
        Recruitment firstB = service.recruitment(filter);

        assertThat(firstA).isEqualTo(recA);
        assertThat(secondA).isEqualTo(recA);
        assertThat(firstB).isEqualTo(recB);
        // Viewer A hit cache on second call; Viewer B missed and loaded separately.
        verify(repository, times(2)).recruitment(any());
    }

    @Test
    void adminAndNonAdminHaveDistinctViewerScopeHashes() {
        when(access.administrator()).thenReturn(true);
        when(access.actor()).thenReturn(viewerA);
        String adminHash = service.viewerScopeHash();

        when(access.administrator()).thenReturn(false);
        when(access.actor()).thenReturn(viewerA);
        String userHash = service.viewerScopeHash();

        assertThat(adminHash).isNotEqualTo(userHash);
    }

    @Test
    void filterHash_changesWhenNormalizedFilterChanges() {
        Filter f1 = baseFilter(null, MarketingPlatform.FACEBOOK);
        Filter f2 = baseFilter(null, MarketingPlatform.TIKTOK);
        Filter f3 = baseFilter(UUID.randomUUID(), MarketingPlatform.FACEBOOK);

        String h1 = MarketingAnalyticsService.filterHash(f1);
        String h2 = MarketingAnalyticsService.filterHash(f2);
        String h3 = MarketingAnalyticsService.filterHash(f3);

        assertThat(h1).isNotEqualTo(h2);
        assertThat(h1).isNotEqualTo(h3);
        assertThat(h2).isNotEqualTo(h3);
        assertThat(h1).isEqualTo(MarketingAnalyticsService.filterHash(baseFilter(null, MarketingPlatform.FACEBOOK)));
    }

    @Test
    void localSingleFlight_preventsStampedeForConcurrentThreads() throws Exception {
        Filter filter = baseFilter(null, null);
        when(access.administrator()).thenReturn(true);
        when(access.actor()).thenReturn(viewerA);

        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger dbCalls = new AtomicInteger();
        Recruitment expected = new Recruitment(42, 30, 20, 15, 12, 8, 5, 4, 2);

        when(repository.recruitment(any())).thenAnswer(inv -> {
            dbCalls.incrementAndGet();
            Thread.sleep(60);
            return expected;
        });

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Recruitment>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.recruitment(filter);
                }));
            }
            start.countDown();

            for (Future<Recruitment> future : futures) {
                assertThat(future.get(5, TimeUnit.SECONDS)).isEqualTo(expected);
            }
        }

        assertThat(dbCalls.get()).isEqualTo(1);
    }

    @Test
    void disabledFeatureFlag_bypassesCache() {
        Filter filter = baseFilter(null, null);
        when(access.administrator()).thenReturn(true);
        when(featureFlags.isEnabled("analytics")).thenReturn(false);
        when(repository.recruitment(any())).thenReturn(new Recruitment(1, 1, 1, 1, 1, 0, 0, 0, 0));

        service.recruitment(filter);
        service.recruitment(filter);

        verify(repository, times(2)).recruitment(any());
    }

    @Test
    void unavailableEpoch_bypassesCache() {
        Filter filter = baseFilter(null, null);
        when(access.administrator()).thenReturn(true);
        when(cacheEpoch.compositeEpoch(tenantId, CacheDomain.MARKETING)).thenReturn(TenantCacheEpoch.UNAVAILABLE_TOKEN);
        when(repository.recruitment(any())).thenReturn(new Recruitment(2, 1, 1, 1, 1, 0, 0, 0, 0));

        service.recruitment(filter);
        service.recruitment(filter);

        verify(repository, times(2)).recruitment(any());
    }

    @Test
    void alerts_usesShortTtlMarketingAlertsCache() {
        Filter filter = baseFilter(null, null);
        when(access.administrator()).thenReturn(true);
        when(repository.params(any(), any(), any(), any())).thenReturn(new MapSqlParameterSource("anchor", LocalDate.of(2026, 1, 15)));
        when(repository.alerts(any(), any(Integer.class), any(Integer.class), any(Integer.class), any(Integer.class)))
                .thenReturn(new ArrayList<>(List.of(new Alert("OVERDUE", 2L, "AVAILABLE"))));
        when(repository.recruitment(any())).thenReturn(new Recruitment(10, 8, 5, 4, 3, 2, 1, 1, 0));
        when(targets.applicable(any(), any(), any())).thenReturn(List.of());
        when(repository.personnelBehindKpi(any())).thenReturn(0L);

        List<Alert> first = service.alerts(filter);
        List<Alert> second = service.alerts(filter);

        assertThat(second).isEqualTo(first);
        verify(repository, times(1)).alerts(any(), any(Integer.class), any(Integer.class), any(Integer.class), any(Integer.class));
        assertThat(cacheManager.getCache("marketingAlerts").getNativeCache()).isNotNull();
    }

    private static Filter baseFilter(UUID teamId, MarketingPlatform platform) {
        return new Filter(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 2, 1),
                teamId,
                null,
                null,
                platform,
                null,
                "DAILY",
                false,
                null,
                null
        );
    }
}
