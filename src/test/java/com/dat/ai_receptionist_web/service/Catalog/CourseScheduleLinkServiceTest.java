package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleLinkDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CourseScheduleLinkServiceTest {

    private final CourseScheduleLinkRepository repository = mock(CourseScheduleLinkRepository.class);
    private final CourseRepository courseRepository = mock(CourseRepository.class);
    private final CourseScheduleRepository courseScheduleRepository = mock(CourseScheduleRepository.class);
    private final CourseScheduleMapper mapper = mock(CourseScheduleMapper.class);
    private final CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);

    private final CourseScheduleLinkService service = newService();

    private CourseScheduleLinkService newService() {
        CourseScheduleLinkService s = new CourseScheduleLinkService(
                repository, courseRepository, courseScheduleRepository, mapper);
        ReflectionTestUtils.setField(s, "cacheInvalidator", cacheInvalidator);
        return s;
    }

    @Test
    void create_linksRequiredScheduleFromAnotherCourseAsStandard() {
        UUID dangCourseId = UUID.randomUUID();
        UUID advancedCourseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();

        Course dangCourse = Course.builder().courseId(dangCourseId).name("Đẳng 1").build();
        Course advancedCourse = Course.builder().courseId(advancedCourseId).name("Nâng cao 1").build();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(advancedCourse)
                .status(ScheduleStatus.ACTIVE)
                .sessionType(SessionType.REQUIRED)
                .startDate(LocalDate.of(2026, 1, 1))
                .build();

        when(courseRepository.findById(dangCourseId)).thenReturn(Optional.of(dangCourse));
        when(courseScheduleRepository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));
        when(repository.existsByCourse_CourseIdAndCourseSchedule_CourseScheduleId(dangCourseId, scheduleId))
                .thenReturn(false);
        when(repository.save(any(CourseScheduleLink.class))).thenAnswer(inv -> {
            CourseScheduleLink l = inv.getArgument(0);
            l.setCourseScheduleLinkId(UUID.randomUUID());
            return l;
        });

        CourseScheduleLinkDTO.Response resp = service.create(
                dangCourseId,
                new CourseScheduleLinkDTO.CreateRequest(scheduleId, SessionType.STANDARD, null, null));

        assertThat(resp.courseId()).isEqualTo(dangCourseId);
        assertThat(resp.sessionType()).isEqualTo(SessionType.STANDARD);
        assertThat(resp.status()).isEqualTo(ScheduleStatus.ACTIVE);
        verify(cacheInvalidator).bumpCurrentTenantEpochAfterCommit(
                CacheDomain.SCHEDULE, CacheDomain.PLAN, CacheDomain.COURSE,
                CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    @Test
    void create_rejectsOwnCourseSchedule() {
        UUID courseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();

        Course course = Course.builder().courseId(courseId).build();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(course)
                .status(ScheduleStatus.ACTIVE)
                .build();

        when(courseRepository.findById(courseId)).thenReturn(Optional.of(course));
        when(courseScheduleRepository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));

        assertThatThrownBy(() -> service.create(
                courseId,
                new CourseScheduleLinkDTO.CreateRequest(scheduleId, SessionType.STANDARD, null, null)))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
    }

    @Test
    void create_rejectsInactiveOrSupersededSchedule() {
        UUID dangCourseId = UUID.randomUUID();
        UUID advancedCourseId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();

        Course dangCourse = Course.builder().courseId(dangCourseId).build();
        Course advancedCourse = Course.builder().courseId(advancedCourseId).build();
        CourseSchedule schedule = CourseSchedule.builder()
                .courseScheduleId(scheduleId)
                .course(advancedCourse)
                .status(ScheduleStatus.ACTIVE)
                .successorScheduleId(UUID.randomUUID())
                .build();

        when(courseRepository.findById(dangCourseId)).thenReturn(Optional.of(dangCourse));
        when(courseScheduleRepository.findDetailedById(scheduleId)).thenReturn(Optional.of(schedule));

        assertThatThrownBy(() -> service.create(
                dangCourseId,
                new CourseScheduleLinkDTO.CreateRequest(scheduleId, SessionType.STANDARD, null, null)))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
    }
}
