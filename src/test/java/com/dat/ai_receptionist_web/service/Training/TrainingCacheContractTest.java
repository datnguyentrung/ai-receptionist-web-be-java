package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.service.Catalog.CourseScheduleService;
import com.dat.ai_receptionist_web.service.Training.session.ClassSessionService;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainingCacheContractTest {

    @Test
    void courseScheduleReadsUseScheduleEpochAndTrainingFlag() throws Exception {
        for (Method method : List.of(
                CourseScheduleService.class.getMethod("list", Pageable.class),
                CourseScheduleService.class.getMethod("get", UUID.class),
                CourseScheduleService.class.getMethod("findResponsesByCourseId", UUID.class),
                CourseScheduleService.class.getMethod("findSimpleResponsesByCourseIds", List.class)
        )) {
            Cacheable cacheable = method.getAnnotation(Cacheable.class);
            assertNotNull(cacheable, method.getName() + " should be @Cacheable");
            assertTrue(cacheable.key().contains("CacheDomain).SCHEDULE"));
            assertTrue(cacheable.condition().contains("@cacheFeatureFlags.isEnabled('training')"));
        }
        Cacheable listCache = CourseScheduleService.class.getMethod("list", Pageable.class).getAnnotation(Cacheable.class);
        assertTrue(listCache.key().contains("compositeEpoch"));
        assertTrue(listCache.key().contains("CacheDomain).SESSION"));
        Cacheable getCache = CourseScheduleService.class.getMethod("get", UUID.class).getAnnotation(Cacheable.class);
        assertTrue(getCache.key().contains("businessToday()"));
    }

    @Test
    void staffBriefAndEnrollmentDetailsUseExpectedEpochs() throws Exception {
        Cacheable staffBrief = CourseStaffAssignmentService.class
                .getMethod("getEffectiveBriefByCourseScheduleIds", Collection.class, LocalDate.class)
                .getAnnotation(Cacheable.class);
        assertNotNull(staffBrief);
        assertTrue(staffBrief.key().contains("CacheDomain).STAFF"));
        assertTrue(staffBrief.condition().contains("@cacheFeatureFlags.isEnabled('training')"));

        Cacheable enrollmentGet = StudentEnrollmentService.class.getMethod("get", UUID.class).getAnnotation(Cacheable.class);
        assertNotNull(enrollmentGet);
        assertTrue(enrollmentGet.key().contains("compositeEpoch"));
        assertTrue(enrollmentGet.key().contains("CacheDomain).ENROLLMENT"));
        assertTrue(enrollmentGet.key().contains("CacheDomain).RBAC"));
        assertTrue(enrollmentGet.key().contains("viewerScopeKey()"));

        Cacheable enrollmentScheduleGet1 = StudentEnrollmentScheduleService.class.getMethod("get", UUID.class).getAnnotation(Cacheable.class);
        assertNotNull(enrollmentScheduleGet1);
        assertTrue(enrollmentScheduleGet1.key().contains("compositeEpoch"));
        assertTrue(enrollmentScheduleGet1.key().contains("CacheDomain).ENROLLMENT"));
        assertTrue(enrollmentScheduleGet1.key().contains("CacheDomain).RBAC"));
        assertTrue(enrollmentScheduleGet1.key().contains("viewerScopeKey()"));

        Cacheable enrollmentScheduleGet2 = StudentEnrollmentScheduleService.class.getMethod("get", UUID.class, UUID.class).getAnnotation(Cacheable.class);
        assertNotNull(enrollmentScheduleGet2);
        assertTrue(enrollmentScheduleGet2.key().contains("compositeEpoch"));
        assertTrue(enrollmentScheduleGet2.key().contains("CacheDomain).ENROLLMENT"));
        assertTrue(enrollmentScheduleGet2.key().contains("CacheDomain).RBAC"));
        assertTrue(enrollmentScheduleGet2.key().contains("viewerScopeKey()"));
    }

    @Test
    void classSessionListAndCalendarIncludeViewerScopeAndPageCap() throws Exception {
        Cacheable listCache = ClassSessionService.class.getMethod("list", Pageable.class).getAnnotation(Cacheable.class);
        assertNotNull(listCache);
        assertTrue(listCache.value().length == 1 && "classSessionList".equals(listCache.value()[0]));
        assertTrue(listCache.key().contains("compositeEpoch"));
        assertTrue(listCache.key().contains("CacheDomain).SESSION"));
        assertTrue(listCache.key().contains("CacheDomain).RBAC"));
        assertTrue(listCache.key().contains("viewerScopeKey()"));
        assertTrue(listCache.condition().contains("pageNumber <= 5"));
        assertTrue(listCache.condition().contains("@cacheFeatureFlags.isEnabled('training')"));

        Cacheable calendarCache = ClassSessionService.class
                .getMethod("getCalendar", LocalDate.class, LocalDate.class)
                .getAnnotation(Cacheable.class);
        assertNotNull(calendarCache);
        assertTrue(calendarCache.value().length == 1 && "classSessionCalendar".equals(calendarCache.value()[0]));
        assertTrue(calendarCache.key().contains("compositeEpoch"));
        assertTrue(calendarCache.key().contains("CacheDomain).SESSION"));
        assertTrue(calendarCache.key().contains("CacheDomain).RBAC"));
        assertTrue(calendarCache.key().contains("viewerScopeKey()"));
        assertTrue(calendarCache.condition().contains("@cacheFeatureFlags.isEnabled('training')"));
    }
}
