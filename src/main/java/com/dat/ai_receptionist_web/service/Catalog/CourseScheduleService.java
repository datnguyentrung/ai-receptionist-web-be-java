package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Training.CourseScheduleLearningProgressService;
import com.dat.ai_receptionist_web.service.Training.CourseStaffAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CourseScheduleService {
    private final CourseScheduleRepository repository;
    private final CourseScheduleLinkRepository courseScheduleLinkRepository;
    private final CourseRepository courseRepository;
    private final BranchRepository branchRepository;
    private final CourseScheduleMapper mapper;
    private final CourseStaffAssignmentService courseStaffAssignmentService;
    private final ClassSessionRepository classSessionRepository;
    private final CourseStaffAssignmentRepository courseStaffAssignmentRepository;
    private final StudentEnrollmentScheduleRepository studentEnrollmentScheduleRepository;
    private final CourseScheduleLearningProgressService courseScheduleLearningProgressService;
    private final CourseScheduleTypeChangeService typeChangeService;
    private final com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver faceImageUrlResolver;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "courseScheduleList",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':schedule:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE, T(com.dat.ai_receptionist_web.cache.CacheDomain).SESSION) + ':list:' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable)",
            condition = "@cacheFeatureFlags.isEnabled('training') and #pageable != null",
            sync = true
    )
    public PageResponse<CourseScheduleDTO.SimpleResponse> list(Pageable pageable) {
        var schedules = repository.findAllDetailed(pageable);
        Map<UUID, com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress> progressByScheduleId =
                courseScheduleLearningProgressService.getByCourseScheduleIds(schedules.getContent().stream()
                        .map(CourseSchedule::getCourseScheduleId)
                        .toList());
        return PageResponse.of(schedules, schedule -> mapper.withLearningProgress(mapper.toSimpleResponse(schedule),
                progressByScheduleId.get(schedule.getCourseScheduleId())));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "courseScheduleDetail",
            key = "T(com.dat.ai_receptionist_web.util.CacheKeys).epochKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE, @cacheEpoch.currentEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE), 'get', T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#id, T(com.dat.ai_receptionist_web.util.CacheKeys).businessToday()))",
            condition = "@cacheFeatureFlags.isEnabled('training') and #id != null",
            unless = "#result == null"
    )
    public CourseScheduleDTO.Response get(UUID id) {
        return toResponseWithStaff(find(id));
    }

    @Transactional
    public CourseScheduleDTO.Response create(CourseScheduleDTO.CreateRequest request) {
        CourseSchedule schedule = new CourseSchedule();
        schedule.setCourse(courseRepository.findById(request.courseId())
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND)));
        apply(schedule, request.branchId(), request.weekday(), request.startTime(), request.endTime(),
                request.startDate(), request.endDate(), request.status(), request.sessionType());
        CourseScheduleDTO.Response response = toResponseWithStaff(repository.save(schedule));
        bumpScheduleCrossDomains();
        return response;
    }

    @Transactional
    public CourseScheduleDTO.Response update(UUID id, CourseScheduleDTO.UpdateRequest request) {
        // Resolve only the scalar first: loading a managed entity before waiting for
        // the lock could retain stale type/end-date values from a concurrent edit.
        UUID courseId = repository.findCourseIdByScheduleId(id)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        courseRepository.findByIdForUpdate(courseId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
        CourseSchedule schedule = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        if (schedule.getSuccessorScheduleId() != null) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Lịch này đã được thay thế. Hãy sửa phiên bản lịch mới.");
        }
        if (schedule.getSessionType() != request.sessionType()) {
            if (!java.util.Objects.equals(schedule.getBranch().getBranchId(), request.branchId())
                    || !java.util.Objects.equals(schedule.getWeekday(), request.weekday())
                    || !java.util.Objects.equals(schedule.getStartTime(), request.startTime())
                    || !java.util.Objects.equals(schedule.getEndTime(), request.endTime())
                    || !java.util.Objects.equals(schedule.getStartDate(), request.startDate())
                    || !java.util.Objects.equals(schedule.getEndDate(), request.endDate())
                    || schedule.getStatus() != request.status()) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                        "Hãy lưu thay đổi ngày, giờ hoặc trạng thái riêng trước khi đổi loại buổi học.");
            }
            CourseScheduleDTO.Response response = mutationResponse(typeChangeService.change(schedule, request.sessionType(), request.effectiveFrom()).getCourseScheduleId());
            bumpScheduleCrossDomains();
            return response;
        }
        if (request.effectiveFrom() != null) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Ngày hiệu lực chỉ áp dụng khi đổi loại buổi học.");
        }
        apply(schedule, request.branchId(), request.weekday(), request.startTime(), request.endTime(),
                request.startDate(), request.endDate(), request.status(), request.sessionType());
        CourseScheduleDTO.Response response = mutationResponse(repository.save(schedule).getCourseScheduleId());
        bumpScheduleCrossDomains();
        return response;
    }

    private CourseScheduleDTO.Response mutationResponse(UUID id) {
        var rows = repository.findMutationResponse(id, LocalDate.now());
        if (rows.isEmpty()) throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND);
        return com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleResponseRow.toResponse(rows, faceImageUrlResolver::resolve);
    }

    @Transactional(readOnly = true)
    public CourseScheduleDTO.TypeChangePolicy typeChangePolicy(UUID id) {
        return typeChangeService.policy(find(id));
    }

    @Transactional
    public void delete(UUID id) {
        CourseSchedule schedule = find(id);
        UUID scheduleId = schedule.getCourseScheduleId();
        if (schedule.getSuccessorScheduleId() != null || repository.existsBySuccessorScheduleId(id)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Không thể xóa lịch thuộc chuỗi phiên bản đổi loại. Hãy kết thúc phiên bản hiện tại nếu cần ngừng sử dụng.");
        }
        if (repository.countByCourse_CourseId(schedule.getCourse().getCourseId()) <= 1) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "A course must retain at least one schedule");
        }
        if (classSessionRepository.existsByCourseSchedule_CourseScheduleId(scheduleId)
                || courseStaffAssignmentRepository.existsByCourseSchedule_CourseScheduleId(scheduleId)
                || studentEnrollmentScheduleRepository.existsByCourseSchedule_CourseScheduleId(scheduleId)
                || courseScheduleLinkRepository.existsByCourseSchedule_CourseScheduleId(scheduleId)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "A course schedule with related sessions, enrollments, staff assignments, or linked courses cannot be deleted");
        }
        repository.delete(schedule);
        bumpScheduleCrossDomains();
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "courseScheduleList",
            key = "T(com.dat.ai_receptionist_web.util.CacheKeys).epochKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE, @cacheEpoch.currentEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE), 'byCourse', T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#courseId, T(com.dat.ai_receptionist_web.util.CacheKeys).businessToday()))",
            condition = "@cacheFeatureFlags.isEnabled('training') and #courseId != null",
            unless = "#result == null"
    )
    public List<CourseScheduleDTO.Response> findResponsesByCourseId(UUID courseId) {
        return toResponsesWithStaff(repository.findDetailedByCourseId(courseId));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "courseScheduleList",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':schedule:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE, T(com.dat.ai_receptionist_web.cache.CacheDomain).SESSION) + ':byCourses:' + #root.target.hashIds(#courseIds)",
            condition = "@cacheFeatureFlags.isEnabled('training') and #courseIds != null and !#courseIds.isEmpty()",
            unless = "#result == null"
    )
    public Map<UUID, List<CourseScheduleDTO.SimpleResponse>> findSimpleResponsesByCourseIds(
            List<UUID> courseIds
    ) {
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        List<CourseSchedule> schedules = repository.findDetailedByCourseIds(courseIds);
        Map<UUID, com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress> progressByScheduleId =
                courseScheduleLearningProgressService.getByCourseScheduleIds(schedules.stream()
                        .map(CourseSchedule::getCourseScheduleId)
                        .toList());
        return schedules.stream()
                .collect(Collectors.groupingBy(
                        schedule -> schedule.getCourse().getCourseId(),
                        LinkedHashMap::new,
                        Collectors.mapping(schedule -> mapper.withLearningProgress(mapper.toSimpleResponse(schedule),
                                progressByScheduleId.get(schedule.getCourseScheduleId())), Collectors.toList())
                ));
    }

    @Transactional
    public void createForCourse(Course course, List<CourseScheduleDTO.UpsertRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "At least one course schedule is required");
        }
        for (CourseScheduleDTO.UpsertRequest request : requests) {
            CourseSchedule schedule = new CourseSchedule();
            schedule.setCourse(course);
            apply(schedule, request.branchId(), request.weekday(), request.startTime(), request.endTime(),
                request.startDate(), request.endDate(), request.status(), request.sessionType());
            repository.save(schedule);
        }
        bumpScheduleCrossDomains();
    }

    public String hashIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return "empty";
        }
        return com.dat.ai_receptionist_web.util.CacheKeys.hash(
                ids.stream().filter(java.util.Objects::nonNull).map(UUID::toString).sorted().toArray());
    }

    private void bumpScheduleCrossDomains() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                CacheDomain.SCHEDULE,
                CacheDomain.SESSION,
                CacheDomain.ENROLLMENT,
                CacheDomain.STAFF
        );
    }

    private CourseScheduleDTO.Response toResponseWithStaff(CourseSchedule schedule) {
        return toResponsesWithStaff(List.of(schedule)).get(0);
    }

    private List<CourseScheduleDTO.Response> toResponsesWithStaff(List<CourseSchedule> schedules) {
        if (schedules.isEmpty()) {
            return List.of();
        }
        Collection<UUID> scheduleIds = schedules.stream()
                .map(CourseSchedule::getCourseScheduleId)
                .toList();
        var staffByScheduleId = courseStaffAssignmentService.getEffectiveBriefByCourseScheduleIds(
                scheduleIds,
                LocalDate.now()
        );
        return schedules.stream()
                .map(schedule -> mapper.toResponse(
                        schedule,
                        staffByScheduleId.getOrDefault(schedule.getCourseScheduleId(), List.of())))
                .toList();
    }

    private CourseSchedule find(UUID id) {
        return repository.findDetailedById(id)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
    }

    private void apply(CourseSchedule schedule, Long branchId, Weekday weekday,
                       java.time.LocalTime startTime, java.time.LocalTime endTime,
                       java.time.LocalDate startDate, java.time.LocalDate endDate, ScheduleStatus status,
                       com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType) {
        if (startTime != null && endTime != null && !endTime.isAfter(startTime)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "End time must be after start time");
        }
        schedule.setSessionType(sessionType);
        LocalDate normalizedEndDate = endDate;
        if (status == ScheduleStatus.INACTIVE && normalizedEndDate == null) {
            LocalDate today = LocalDate.now();
            normalizedEndDate = today.isBefore(startDate) ? startDate : today;
        } else if (schedule.getStatus() == ScheduleStatus.INACTIVE && status == ScheduleStatus.ACTIVE) {
            normalizedEndDate = null;
        }

        if (normalizedEndDate != null && normalizedEndDate.isBefore(startDate)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Schedule end date must not precede start date");
        }
        if (schedule.getBranch() == null || !java.util.Objects.equals(schedule.getBranch().getBranchId(), branchId)) {
            schedule.setBranch(branchRepository.findById(branchId)
                    .orElseThrow(() -> new ApiException(CoreErrorCode.BRANCH_NOT_FOUND)));
        }
        schedule.setWeekday(weekday);
        schedule.setStartTime(startTime);
        schedule.setEndTime(endTime);
        schedule.setStartDate(startDate);
        schedule.setEndDate(normalizedEndDate);
        schedule.setStatus(status);
    }
}
