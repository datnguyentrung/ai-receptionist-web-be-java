package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseSessionPlanningService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CourseService {
    private final com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository trainingPlans;
    private final CourseRepository repository;
    private final CourseMapper mapper;
    private final CourseScheduleService courseScheduleService;
    private final CourseSessionPlanningService planningService;
    private final StudentEnrollmentRepository studentEnrollmentRepository;
    private final ClassSessionRepository classSessionRepository;
    @Autowired(required = false)
    private CurrentAccessContextResolver accessContextResolver;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    @Cacheable(
            value = "courseList",
            condition = "@cacheFeatureFlags.isEnabled('reference') && (#pageable == null || #pageable.isUnpaged() || #pageable.pageNumber <= 5)",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).COURSE, T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), null, null, T(com.dat.ai_receptionist_web.util.CacheKeys).businessToday()) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable)",
            cacheManager = "redisCacheManager")
    public PageResponse<CourseDTO.SimpleResponse> list(Pageable pageable) {
        return list(null, null, pageable);
    }

    @Transactional(readOnly = true)
    @Cacheable(
            value = "courseList",
            condition = "@cacheFeatureFlags.isEnabled('reference') && (#pageable == null || #pageable.isUnpaged() || #pageable.pageNumber <= 5)",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).COURSE, T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), #search == null ? null : #search.trim(), #status, T(com.dat.ai_receptionist_web.util.CacheKeys).businessToday()) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable)",
            cacheManager = "redisCacheManager")
    public PageResponse<CourseDTO.SimpleResponse> list(String search, CourseStatus status, Pageable pageable) {
        Page<Course> courses = repository.findList(search == null ? null : search.trim(), status, pageable);
        List<UUID> courseIds = courses.getContent().stream()
                .map(Course::getCourseId)
                .toList();
        LocalDate currentDate = LocalDate.now();
        Map<UUID, Integer> currentStudentCountByCourseId =
                getCurrentStudentCountByCourseIds(courseIds, currentDate);
        return PageResponse.of(courses, course -> mapper.toSimpleResponse(
                course,
                currentStudentCountByCourseId.getOrDefault(course.getCourseId(), 0)));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            value = "courseDetail",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).COURSE, T(com.dat.ai_receptionist_web.cache.CacheDomain).PLAN, T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE, T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), #id, T(com.dat.ai_receptionist_web.util.CacheKeys).businessToday(), T(com.dat.ai_receptionist_web.util.SecurityUtil).getCurrentUserId().orElse(null), T(com.dat.ai_receptionist_web.util.SecurityUtil).getJwt().isPresent() ? T(com.dat.ai_receptionist_web.util.SecurityUtil).getJwt().get().getClaim('authorizationVersion') : null)",
            cacheManager = "redisCacheManager")
    public CourseDTO.Response get(UUID id) {
        Course course = find(id);
        return toResponseWithStaff(course);
    }

    @Transactional
    public CourseDTO.Response create(CourseDTO.CreateRequest request) {
        Course entity = new Course();
        entity.setCapacity(request.capacity());
        entity.setStatus(request.status());
        entity.setName(request.name());
        entity.setLevel(request.level());
        Course saved = repository.save(entity);
        courseScheduleService.createForCourse(saved, request.courseSchedules());
        if (saved.getStatus() == CourseStatus.ACTIVE) {
            planningService.maintainGenerationHorizon();
        }
        bumpCourseDomains();
        return toResponseWithStaff(saved);
    }

    @Transactional
    public CourseDTO.Response update(UUID id, CourseDTO.UpdateRequest request) {
        Course entity = find(id);
        ScheduleLevel previousLevel = entity.getLevel();
        entity.setName(request.name());
        entity.setLevel(request.level());
        entity.setCapacity(request.capacity());
        entity.setStatus(request.status());
        Course saved = repository.save(entity);
        if (previousLevel != saved.getLevel()) {
            classSessionRepository.updateFutureScheduleLevel(
                    saved.getCourseId(), LocalDate.now(), saved.getLevel().name());
        }
        if (saved.getStatus() == CourseStatus.ACTIVE) {
            planningService.maintainGenerationHorizon();
        }
        bumpCourseDomains();
        return toResponseWithStaff(saved);
    }

    @Transactional
    public void delete(UUID id) {
        Course entity = find(id);
        if (trainingPlans.existsByCourse_CourseId(id)) throw new ApiException(CatalogErrorCode.TRAINING_PLAN_IN_USE);
        entity.setStatus(CourseStatus.CANCELLED);
        bumpCourseDomains();
    }

    private void bumpCourseDomains() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.COURSE,
                    CacheDomain.PLAN,
                    CacheDomain.SCHEDULE,
                    CacheDomain.ENROLLMENT,
                    CacheDomain.SESSION
            );
        }
    }

    private Course find(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
    }

    private CourseDTO.Response toResponseWithStaff(Course course) {
        LocalDate currentDate = LocalDate.now();
        int currentStudentCount = Math.toIntExact(studentEnrollmentRepository.countCurrentStudentsByCourseId(
                course.getCourseId(),
                currentDate));
        CourseDTO.Response base = mapper.withSchedules(
                mapper.toResponse(course, currentStudentCount),
                courseScheduleService.findResponsesByCourseId(course.getCourseId()));
        if (base == null || accessContextResolver == null || SecurityUtil.getJwt().isEmpty()) {
            return base;
        }
        AccessContext context = accessContextResolver.current();
        boolean hasTrainingPlans = trainingPlans.existsByCourse_CourseId(course.getCourseId());
        CourseDTO.Capabilities capabilities = new CourseDTO.Capabilities(
                context.hasPermission(PermissionDefinition.COURSE_UPDATE.getCode()),
                context.hasPermission(PermissionDefinition.COURSE_DELETE.getCode()) && !hasTrainingPlans,
                context.hasPermission(PermissionDefinition.COURSE_UPDATE.getCode()),
                context.hasPermission(PermissionDefinition.CLASS_SESSION_CREATE.getCode())
                        && course.getStatus() == CourseStatus.ACTIVE,
                context.hasPermission(PermissionDefinition.COURSE_STAFF_ASSIGNMENT_CREATE.getCode())
                        || context.hasPermission(PermissionDefinition.COURSE_STAFF_ASSIGNMENT_UPDATE.getCode())
                        || context.hasPermission(PermissionDefinition.COURSE_STAFF_ASSIGNMENT_DELETE.getCode())
        );
        return base.withCapabilities(hasTrainingPlans, capabilities);
    }

    private Map<UUID, Integer> getCurrentStudentCountByCourseIds(List<UUID> courseIds,
                                                                 LocalDate currentDate) {
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        return studentEnrollmentRepository.countCurrentStudentsByCourseIds(courseIds, currentDate).stream()
                .collect(Collectors.toMap(
                        StudentEnrollmentRepository.CourseStudentCount::getCourseId,
                        count -> Math.toIntExact(count.getStudentCount()),
                        (left, right) -> left,
                        LinkedHashMap::new));
    }

}
