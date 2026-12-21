package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Core.BranchStatus;
import com.dat.ai_receptionist_web.mapper.Core.BranchMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import org.junit.jupiter.api.Test;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class BranchServiceCacheTest {

    @Test
    void listAndGetHitCacheWithinSameTenantAndIsolateAcrossTenants() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            BranchRepository branchRepository = context.getBean(BranchRepository.class);
            BranchMapper branchMapper = context.getBean(BranchMapper.class);
            CourseScheduleRepository scheduleRepository = context.getBean(CourseScheduleRepository.class);
            BranchService service = context.getBean(BranchService.class);

            Branch branch = Branch.builder().branchId(10L).name("Main").status(BranchStatus.OPERATING).build();
            BranchDTO.SimpleResponse simple = new BranchDTO.SimpleResponse(
                    10L, "Main", "Addr", "0900", BranchLocation.INDOOR, BranchStatus.OPERATING);
            BranchDTO.Response detail = new BranchDTO.Response(
                    10L, "Main", "Addr", "0900", LocalDate.now(), BranchLocation.INDOOR,
                    BranchStatus.OPERATING, null, null, List.of());

            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();
            Pageable page0 = PageRequest.of(0, 10);

            when(branchRepository.findAllByTenantId(any(), eq(page0))).thenReturn(new PageImpl<>(List.of(branch)));
            when(branchMapper.toSimpleResponse(branch)).thenReturn(simple);
            when(branchRepository.findById(10L)).thenReturn(Optional.of(branch));
            when(scheduleRepository.findSchedulesByBranchId(10L)).thenReturn(List.of());
            when(branchMapper.toResponse(branch, List.of())).thenReturn(detail);
            when(branchMapper.toResponse(branch)).thenReturn(detail);
            when(branchRepository.findAll()).thenReturn(List.of(branch));
            when(branchMapper.toResponseList(List.of(branch))).thenReturn(List.of(detail));

            TenantContext.runWithTenant(tenantA, () -> {
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.get(10L)).isEqualTo(detail);
                assertThat(service.get(10L)).isEqualTo(detail);
                assertThat(service.getAllBranches()).hasSize(1);
                assertThat(service.getAllBranches()).hasSize(1);
                assertThat(service.getBranchById(10L)).isEqualTo(detail);
                assertThat(service.getBranchById(10L)).isEqualTo(detail);
            });

            verify(branchRepository, times(1)).findAllByTenantId(tenantA, page0);
            verify(branchRepository, times(2)).findById(10L);
            verify(branchRepository, times(1)).findAll();

            // Tenant B must miss cache and query repository separately
            TenantContext.runWithTenant(tenantB, () -> {
                service.list(page0);
                service.get(10L);
            });

            verify(branchRepository, times(1)).findAllByTenantId(tenantB, page0);
            verify(branchRepository, times(3)).findById(10L);
        }
    }

    @Test
    void listSkipsCacheForDeepPages() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            BranchRepository branchRepository = context.getBean(BranchRepository.class);
            BranchService service = context.getBean(BranchService.class);

            Pageable deepPage = PageRequest.of(6, 10);
            when(branchRepository.findAllByTenantId(any(), eq(deepPage))).thenReturn(new PageImpl<>(List.of()));

            service.list(deepPage);
            service.list(deepPage);

            verify(branchRepository, times(2)).findAllByTenantId(any(), eq(deepPage));
        }
    }

    @Test
    void mutationsBumpCrossDomainEpochsAfterCommitAndNotOnRollback() {
        CacheInvalidator invalidator = mock(CacheInvalidator.class);
        BranchRepository branchRepository = mock(BranchRepository.class);
        BranchMapper branchMapper = mock(BranchMapper.class);
        CourseScheduleRepository scheduleRepository = mock(CourseScheduleRepository.class);
        BranchService service = new BranchService(branchRepository, branchMapper, scheduleRepository);
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);

        Branch branch = Branch.builder().branchId(1L).name("B1").status(BranchStatus.OPERATING).build();
        BranchDTO.CreateRequest req = new BranchDTO.CreateRequest(
                "B1", "Addr", "0900", LocalDate.now(), BranchLocation.INDOOR, BranchStatus.OPERATING);
        when(branchMapper.toEntity(req)).thenReturn(branch);
        when(branchRepository.save(branch)).thenReturn(branch);
        when(branchMapper.toResponse(branch)).thenReturn(mock(BranchDTO.Response.class));

        UUID tenantId = TenantContext.requireTenantId();

        // Commit path -> invalidator receives bumpEpochAfterCommit with all 4 domains
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.create(req);
            verify(invalidator).bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.BRANCH,
                    CacheDomain.COURSE,
                    CacheDomain.SCHEDULE,
                    CacheDomain.SESSION
            );
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        // Real CacheInvalidator + rollback -> TenantCacheEpoch is NOT bumped
        TenantCacheEpoch realEpoch = mock(TenantCacheEpoch.class);
        CacheInvalidator realInvalidator = new CacheInvalidator(
                mock(CacheManager.class),
                realEpoch,
                mock(com.dat.ai_receptionist_web.cache.CacheMetrics.class),
                mock(org.springframework.beans.factory.ObjectProvider.class)
        );
        ReflectionTestUtils.setField(service, "cacheInvalidator", realInvalidator);

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            when(branchRepository.findById(1L)).thenReturn(Optional.of(branch));
            service.delete(1L);
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
        verifyNoInteractions(realEpoch);
    }

    @Configuration
    @EnableCaching
    static class TestConfig {
        @Bean
        CacheManager redisCacheManager() {
            return new ConcurrentMapCacheManager("branchList", "branchDetail");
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
        BranchRepository branchRepository() {
            return mock(BranchRepository.class);
        }

        @Bean
        BranchMapper branchMapper() {
            return mock(BranchMapper.class);
        }

        @Bean
        CourseScheduleRepository courseScheduleRepository() {
            return mock(CourseScheduleRepository.class);
        }

        @Bean
        BranchService branchService(
                BranchRepository branchRepository,
                BranchMapper branchMapper,
                CourseScheduleRepository courseScheduleRepository
        ) {
            return new BranchService(branchRepository, branchMapper, courseScheduleRepository);
        }
    }
}
