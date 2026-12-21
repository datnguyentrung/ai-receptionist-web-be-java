package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Position;
import com.dat.ai_receptionist_web.dto.Core.PositionDTO;
import com.dat.ai_receptionist_web.mapper.Core.PositionMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class PositionServiceCacheTest {

    @Test
    void listAndGetCacheAndIsolateAcrossTenants() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            PositionRepository repository = context.getBean(PositionRepository.class);
            PositionMapper mapper = context.getBean(PositionMapper.class);
            PositionService service = context.getBean(PositionService.class);

            UUID posId = UUID.randomUUID();
            Position pos = Position.builder().positionId(posId).code("COACH").name("Coach").active(true).build();
            PositionDTO.SimpleResponse simple = new PositionDTO.SimpleResponse(posId, "COACH", "Coach", true, 2L);
            PositionDTO.Response detail = new PositionDTO.Response(posId, "COACH", "Coach", null, true, 2L, null, null);
            Pageable page0 = PageRequest.of(0, 10);

            when(repository.findAll(page0)).thenReturn(new PageImpl<>(List.of(pos)));
            when(repository.countPersonsByPositionIds(anyCollection())).thenReturn(List.of());
            when(mapper.toSimpleResponse(pos, 0L)).thenReturn(simple);
            when(repository.findById(posId)).thenReturn(Optional.of(pos));
            when(repository.countPersonsByPositionId(posId)).thenReturn(2L);
            when(mapper.toResponse(pos, 2L)).thenReturn(detail);

            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();

            TenantContext.runWithTenant(tenantA, () -> {
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.get(posId)).isEqualTo(detail);
                assertThat(service.get(posId)).isEqualTo(detail);
            });

            verify(repository, times(1)).findAll(page0);
            verify(repository, times(1)).findById(posId);

            TenantContext.runWithTenant(tenantB, () -> {
                service.list(page0);
                service.get(posId);
            });

            verify(repository, times(2)).findAll(page0);
            verify(repository, times(2)).findById(posId);
        }
    }

    @Test
    void mutationsBumpPositionPersonAndStaffAndRollbackDoesNotBump() {
        PositionRepository repository = mock(PositionRepository.class);
        PositionMapper mapper = mock(PositionMapper.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        PositionService service = new PositionService(repository, mapper, personRepository);
        CacheInvalidator invalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);

        UUID posId = UUID.randomUUID();
        Position pos = Position.builder().positionId(posId).code("COACH").name("Coach").active(true).build();
        when(repository.findById(posId)).thenReturn(Optional.of(pos));

        service.delete(posId);
        verify(invalidator).bumpCurrentTenantEpochAfterCommit(
                CacheDomain.POSITION,
                CacheDomain.PERSON,
                CacheDomain.STAFF
        );

        // Verify rollback skips epoch bump
        TenantCacheEpoch realEpoch = mock(TenantCacheEpoch.class);
        @SuppressWarnings("unchecked")
        CacheInvalidator realInvalidator = new CacheInvalidator(
                mock(CacheManager.class), realEpoch, mock(CacheMetrics.class), mock(ObjectProvider.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", realInvalidator);

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.delete(posId);
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
        verifyNoInteractions(realEpoch);
    }

    @Test
    void systemPositionSynchronizerBumpsPositionEpochAfterUpsert() {
        PositionRepository repository = mock(PositionRepository.class);
        CacheInvalidator invalidator = mock(CacheInvalidator.class);
        SystemPositionSynchronizer synchronizer = new SystemPositionSynchronizer(repository);
        ReflectionTestUtils.setField(synchronizer, "cacheInvalidator", invalidator);
        when(repository.findByUpperCodes(anyCollection())).thenReturn(List.of());

        synchronizer.syncSystemPositions();

        verify(invalidator).bumpEpochAfterCommit(TenantContext.requireTenantId(), CacheDomain.POSITION);
    }

    @Configuration
    @EnableCaching
    static class TestConfig {
        @Bean
        CacheManager redisCacheManager() {
            return new ConcurrentMapCacheManager("positionList", "positionDetail");
        }

        @Bean("cacheFeatureFlags")
        CacheFeatureFlags cacheFeatureFlags() {
            return new CacheFeatureFlags(new MockEnvironment());
        }

        @Bean("cacheEpoch")
        TenantCacheEpoch cacheEpoch() {
            TenantCacheEpoch epoch = mock(TenantCacheEpoch.class);
            when(epoch.currentEpoch(any(CacheDomain.class))).thenReturn(1L);
            when(epoch.compositeEpoch(any(CacheDomain[].class))).thenReturn("e1");
            return epoch;
        }

        @Bean
        PositionRepository positionRepository() {
            return mock(PositionRepository.class);
        }

        @Bean
        PositionMapper positionMapper() {
            return mock(PositionMapper.class);
        }

        @Bean
        PersonRepository personRepository() {
            return mock(PersonRepository.class);
        }

        @Bean
        PositionService positionService(
                PositionRepository positionRepository,
                PositionMapper positionMapper,
                PersonRepository personRepository
        ) {
            return new PositionService(positionRepository, positionMapper, personRepository);
        }
    }
}
