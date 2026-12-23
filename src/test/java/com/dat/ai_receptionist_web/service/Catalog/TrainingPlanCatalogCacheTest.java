package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlanAddon;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanAddonDTO;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanDTO;
import com.dat.ai_receptionist_web.enums.Catalog.AddonStatus;
import com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.mapper.Catalog.TrainingPlanAddonMapper;
import com.dat.ai_receptionist_web.mapper.Catalog.TrainingPlanMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanAddonRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.EnrollmentAddonPurchaseRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class TrainingPlanCatalogCacheTest {

    @Test
    void planAddonAndRegistrationCacheAndIsolateAcrossTenants() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            TrainingPlanRepository planRepo = context.getBean(TrainingPlanRepository.class);
            TrainingPlanAddonRepository addonRepo = context.getBean(TrainingPlanAddonRepository.class);
            TrainingPlanMapper planMapper = context.getBean(TrainingPlanMapper.class);
            TrainingPlanAddonMapper addonMapper = context.getBean(TrainingPlanAddonMapper.class);
            TrainingPlanService planService = context.getBean(TrainingPlanService.class);
            TrainingPlanAddonService addonService = context.getBean(TrainingPlanAddonService.class);
            TrainingPlanRegistrationService regService = context.getBean(TrainingPlanRegistrationService.class);

            UUID planId = UUID.randomUUID();
            UUID courseId = UUID.randomUUID();
            UUID addonId = UUID.randomUUID();
            Course course = Course.builder().courseId(courseId).name("Course A").level(ScheduleLevel.BASIC).build();
            TrainingPlan plan = TrainingPlan.builder()
                    .trainingPlanId(planId).course(course).durationMonths(3)
                    .requiredSessionsPerWeek(1).standardSessionsPerWeek(1)
                    .includedSessionCount(24).basePrice(BigDecimal.TEN).finalPrice(BigDecimal.TEN)
                    .status(TrainingPlanStatus.ACTIVE).build();
            TrainingPlanDTO.SimpleResponse planSimple = new TrainingPlanDTO.SimpleResponse(
                    planId, null, 1, 1, ScheduleLevel.BASIC, 3, 24,
                    BigDecimal.TEN, BigDecimal.TEN, TrainingPlanStatus.ACTIVE);
            TrainingPlanAddon addon = TrainingPlanAddon.builder()
                    .trainingPlanAddonId(addonId).trainingPlan(plan).name("Extra")
                    .extraSessionsPerWeek(1).price(BigDecimal.ONE).status(AddonStatus.ACTIVE).build();
            TrainingPlanAddonDTO.Response addonDetail = new TrainingPlanAddonDTO.Response(
                    addonId, null, "Extra", 1, BigDecimal.ONE, AddonStatus.ACTIVE);

            var page0 = PageRequest.of(0, 10);
            when(planRepo.findAllFiltered(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0))
                    .thenReturn(new PageImpl<>(List.of(plan)));
            when(planMapper.toSimpleResponse(plan)).thenReturn(planSimple);
            when(planRepo.findById(planId)).thenReturn(Optional.of(plan));
            when(planRepo.findByStatusOrderByDurationMonthsAsc(TrainingPlanStatus.ACTIVE)).thenReturn(List.of(plan));
            when(planRepo.findByTrainingPlanIdAndStatus(planId, TrainingPlanStatus.ACTIVE)).thenReturn(Optional.of(plan));
            when(addonRepo.findDetailedById(addonId)).thenReturn(Optional.of(addon));
            when(addonMapper.toResponse(addon)).thenReturn(addonDetail);

            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();
            LocalDate start = LocalDate.now();

            TenantContext.runWithTenant(tenantA, () -> {
                assertThat(planService.list(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0).getContent()).hasSize(1);
                assertThat(planService.list(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0).getContent()).hasSize(1);
                assertThat(planService.get(planId).trainingPlanId()).isEqualTo(planId);
                assertThat(planService.get(planId).trainingPlanId()).isEqualTo(planId);
                assertThat(addonService.get(addonId)).isEqualTo(addonDetail);
                assertThat(addonService.get(addonId)).isEqualTo(addonDetail);
                assertThat(regService.catalog()).hasSize(1);
                assertThat(regService.catalog()).hasSize(1);
                assertThat(regService.options(planId, start).trainingPlanId()).isEqualTo(planId);
                assertThat(regService.options(planId, start).trainingPlanId()).isEqualTo(planId);
            });

            verify(planRepo, times(1)).findAllFiltered(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0);
            verify(planRepo, times(1)).findById(planId);
            verify(addonRepo, times(1)).findDetailedById(addonId);
            verify(planRepo, times(1)).findByStatusOrderByDurationMonthsAsc(TrainingPlanStatus.ACTIVE);
            verify(planRepo, times(1)).findByTrainingPlanIdAndStatus(planId, TrainingPlanStatus.ACTIVE);

            TenantContext.runWithTenant(tenantB, () -> {
                planService.list(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0);
                regService.catalog();
            });

            verify(planRepo, times(2)).findAllFiltered(TrainingPlanStatus.ACTIVE, ScheduleLevel.BASIC, courseId, page0);
            verify(planRepo, times(2)).findByStatusOrderByDurationMonthsAsc(TrainingPlanStatus.ACTIVE);
        }
    }

    @Test
    void planAndAddonMutationsBumpPlanAndEnrollmentDomains() {
        TrainingPlanRepository planRepo = mock(TrainingPlanRepository.class);
        TrainingPlanAddonRepository addonRepo = mock(TrainingPlanAddonRepository.class);
        CoursePurchaseRepository purchases = mock(CoursePurchaseRepository.class);
        EnrollmentAddonPurchaseRepository addonPurchases = mock(EnrollmentAddonPurchaseRepository.class);
        CacheInvalidator invalidator = mock(CacheInvalidator.class);

        TrainingPlanService planService = new TrainingPlanService(
                planRepo, mock(CourseRepository.class), addonRepo, purchases, addonPurchases,
                mock(StudentEnrollmentScheduleRepository.class), mock(StudentSessionBookingRepository.class),
                mock(TrainingPlanMapper.class), mock(TrainingPlanAddonMapper.class));
        ReflectionTestUtils.setField(planService, "cacheInvalidator", invalidator);

        TrainingPlanAddonService addonService = new TrainingPlanAddonService(
                addonRepo, planService, addonPurchases, mock(TrainingPlanAddonMapper.class));
        ReflectionTestUtils.setField(addonService, "cacheInvalidator", invalidator);

        UUID planId = UUID.randomUUID();
        UUID addonId = UUID.randomUUID();
        TrainingPlan plan = TrainingPlan.builder().trainingPlanId(planId).build();
        TrainingPlanAddon addon = TrainingPlanAddon.builder().trainingPlanAddonId(addonId).build();
        when(planRepo.findById(planId)).thenReturn(Optional.of(plan));
        when(purchases.existsByTrainingPlan_TrainingPlanId(planId)).thenReturn(false);
        when(addonRepo.findByTrainingPlan_TrainingPlanId(planId)).thenReturn(List.of());
        when(addonRepo.findDetailedById(addonId)).thenReturn(Optional.of(addon));
        when(addonPurchases.existsByAddon_TrainingPlanAddonId(addonId)).thenReturn(false);

        planService.delete(planId);
        addonService.delete(addonId);

        verify(invalidator, times(2)).bumpCurrentTenantEpochAfterCommit(
                CacheDomain.PLAN,
                CacheDomain.ENROLLMENT
        );
    }

    @Configuration
    @EnableCaching
    static class TestConfig {
        @Bean
        CacheManager redisCacheManager() {
            return new ConcurrentMapCacheManager(
                    "trainingPlanList", "trainingPlanDetail",
                    "trainingPlanAddonList", "trainingPlanAddonDetail",
                    "trainingPlanCatalog", "trainingPlanOptions");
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

        @Bean TrainingPlanRepository planRepo() { return mock(TrainingPlanRepository.class); }
        @Bean CourseRepository courseRepo() { return mock(CourseRepository.class); }
        @Bean TrainingPlanAddonRepository addonRepo() { return mock(TrainingPlanAddonRepository.class); }
        @Bean CoursePurchaseRepository purchaseRepo() { return mock(CoursePurchaseRepository.class); }
        @Bean EnrollmentAddonPurchaseRepository addonPurchaseRepo() { return mock(EnrollmentAddonPurchaseRepository.class); }
        @Bean StudentEnrollmentScheduleRepository enrollmentScheduleRepo() { return mock(StudentEnrollmentScheduleRepository.class); }
        @Bean StudentSessionBookingRepository bookingRepo() { return mock(StudentSessionBookingRepository.class); }
        @Bean TrainingPlanMapper planMapper() { return mock(TrainingPlanMapper.class); }
        @Bean TrainingPlanAddonMapper addonMapper() { return mock(TrainingPlanAddonMapper.class); }
        @Bean CourseScheduleRepository scheduleRepo() { return mock(CourseScheduleRepository.class); }
        @Bean CourseMapper courseMapper() { return mock(CourseMapper.class); }
        @Bean TrainingPlanSchedulePolicy policy() { return new TrainingPlanSchedulePolicy(); }

        @Bean
        TrainingPlanService planService(
                TrainingPlanRepository planRepo, CourseRepository courseRepo,
                TrainingPlanAddonRepository addonRepo, CoursePurchaseRepository purchaseRepo,
                EnrollmentAddonPurchaseRepository addonPurchaseRepo,
                StudentEnrollmentScheduleRepository enrollmentScheduleRepo,
                StudentSessionBookingRepository bookingRepo,
                TrainingPlanMapper planMapper, TrainingPlanAddonMapper addonMapper) {
            return new TrainingPlanService(planRepo, courseRepo, addonRepo, purchaseRepo, addonPurchaseRepo,
                    enrollmentScheduleRepo, bookingRepo, planMapper, addonMapper);
        }

        @Bean
        TrainingPlanAddonService addonService(
                TrainingPlanAddonRepository addonRepo, TrainingPlanService planService,
                EnrollmentAddonPurchaseRepository addonPurchaseRepo, TrainingPlanAddonMapper addonMapper) {
            return new TrainingPlanAddonService(addonRepo, planService, addonPurchaseRepo, addonMapper);
        }

        @Bean
        TrainingPlanRegistrationService regService(
                TrainingPlanRepository planRepo, CourseScheduleRepository scheduleRepo,
                CourseMapper courseMapper, TrainingPlanSchedulePolicy policy) {
            return new TrainingPlanRegistrationService(planRepo, scheduleRepo, org.mockito.Mockito.mock(CourseScheduleLinkRepository.class), courseMapper, policy);
        }
    }
}
