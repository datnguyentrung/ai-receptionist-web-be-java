package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheFeatureFlags;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseSessionPlanningService;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class CourseServiceCacheTest {

    @Test
    void listAndGetHitCacheAndIsolateAcrossTenants() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            CourseRepository repository = context.getBean(CourseRepository.class);
            CourseMapper mapper = context.getBean(CourseMapper.class);
            StudentEnrollmentRepository enrollmentRepository = context.getBean(StudentEnrollmentRepository.class);
            CourseScheduleService scheduleService = context.getBean(CourseScheduleService.class);
            CourseService service = context.getBean(CourseService.class);

            UUID courseId = UUID.randomUUID();
            Course course = Course.builder()
                    .courseId(courseId).name("Basic").level(ScheduleLevel.BASIC)
                    .capacity(20).status(CourseStatus.ACTIVE).build();
            CourseDTO.SimpleResponse simple = new CourseDTO.SimpleResponse(
                    courseId, "Basic", ScheduleLevel.BASIC, 20, 0, CourseStatus.ACTIVE);
            CourseDTO.Response detail = new CourseDTO.Response(
                    courseId, List.of(), "Basic", ScheduleLevel.BASIC, 20, 0, CourseStatus.ACTIVE, null, null, null);
            Pageable page0 = PageRequest.of(0, 10);

            when(repository.findList(null, null, page0)).thenReturn(new PageImpl<>(List.of(course)));
            when(enrollmentRepository.countCurrentStudentsByCourseIds(anyList(), eq(LocalDate.now()))).thenReturn(List.of());
            when(mapper.toSimpleResponse(course, 0)).thenReturn(simple);
            when(repository.findById(courseId)).thenReturn(Optional.of(course));
            when(enrollmentRepository.countCurrentStudentsByCourseId(courseId, LocalDate.now())).thenReturn(0L);
            when(mapper.toResponse(course, 0)).thenReturn(detail);
            when(scheduleService.findResponsesByCourseId(courseId)).thenReturn(List.of());
            when(mapper.withSchedules(detail, List.of())).thenReturn(detail);

            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();

            TenantContext.runWithTenant(tenantA, () -> {
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.list(page0).getContent()).hasSize(1);
                assertThat(service.get(courseId)).isEqualTo(detail);
                assertThat(service.get(courseId)).isEqualTo(detail);
            });

            verify(repository, times(1)).findList(null, null, page0);
            verify(repository, times(1)).findById(courseId);

            TenantContext.runWithTenant(tenantB, () -> {
                service.list(page0);
                service.get(courseId);
            });

            verify(repository, times(2)).findList(null, null, page0);
            verify(repository, times(2)).findById(courseId);
        }
    }

    @Test
    void mutationsBumpCoursePlanScheduleEnrollmentSessionAndNotOnRollback() {
        TrainingPlanRepository trainingPlans = mock(TrainingPlanRepository.class);
        CourseRepository repository = mock(CourseRepository.class);
        CourseService service = new CourseService(
                trainingPlans,
                repository,
                mock(CourseMapper.class),
                mock(CourseScheduleService.class),
                mock(CourseSessionPlanningService.class),
                mock(StudentEnrollmentRepository.class),
                mock(ClassSessionRepository.class)
        );
        CacheInvalidator invalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "cacheInvalidator", invalidator);

        UUID courseId = UUID.randomUUID();
        Course course = Course.builder().courseId(courseId).name("Basic").status(CourseStatus.ACTIVE).build();
        when(repository.findById(courseId)).thenReturn(Optional.of(course));
        when(trainingPlans.existsByCourse_CourseId(courseId)).thenReturn(false);

        service.delete(courseId);
        verify(invalidator).bumpCurrentTenantEpochAfterCommit(
                CacheDomain.COURSE,
                CacheDomain.PLAN,
                CacheDomain.SCHEDULE,
                CacheDomain.ENROLLMENT,
                CacheDomain.SESSION
        );

        TenantCacheEpoch realEpoch = mock(TenantCacheEpoch.class);
        @SuppressWarnings("unchecked")
        CacheInvalidator realInvalidator = new CacheInvalidator(
                mock(CacheManager.class), realEpoch, mock(CacheMetrics.class), mock(ObjectProvider.class));
        ReflectionTestUtils.setField(service, "cacheInvalidator", realInvalidator);

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.delete(courseId);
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
            return new ConcurrentMapCacheManager("courseList", "courseDetail", "courseScheduleList");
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
        TrainingPlanRepository trainingPlanRepository() {
            return mock(TrainingPlanRepository.class);
        }

        @Bean
        CourseRepository courseRepository() {
            return mock(CourseRepository.class);
        }

        @Bean
        CourseMapper courseMapper() {
            return mock(CourseMapper.class);
        }

        @Bean
        CourseScheduleService courseScheduleService() {
            return mock(CourseScheduleService.class);
        }

        @Bean
        CourseSessionPlanningService planningService() {
            return mock(CourseSessionPlanningService.class);
        }

        @Bean
        StudentEnrollmentRepository enrollmentRepository() {
            return mock(StudentEnrollmentRepository.class);
        }

        @Bean
        ClassSessionRepository classSessionRepository() {
            return mock(ClassSessionRepository.class);
        }

        @Bean
        CourseService courseService(
                TrainingPlanRepository trainingPlans,
                CourseRepository repository,
                CourseMapper mapper,
                CourseScheduleService scheduleService,
                CourseSessionPlanningService planningService,
                StudentEnrollmentRepository enrollmentRepository,
                ClassSessionRepository classSessionRepository
        ) {
            return new CourseService(trainingPlans, repository, mapper, scheduleService,
                    planningService, enrollmentRepository, classSessionRepository);
        }
    }
}
