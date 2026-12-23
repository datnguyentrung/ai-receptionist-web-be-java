package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleLinkDTO;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CourseScheduleLinkService {
    private final CourseScheduleLinkRepository repository;
    private final CourseRepository courseRepository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final CourseScheduleMapper courseScheduleMapper;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public List<CourseScheduleLinkDTO.Response> listByCourse(UUID courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new ApiException(CatalogErrorCode.COURSE_NOT_FOUND);
        }
        return repository.findDetailedByCourseId(courseId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public List<CourseScheduleLinkDTO.Response> create(UUID courseId, CourseScheduleLinkDTO.CreateRequest request) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
        validateDates(request.startDate(), request.endDate());

        Set<UUID> uniqueScheduleIds = new LinkedHashSet<>(request.courseScheduleIds());
        Map<UUID, CourseSchedule> schedulesById = courseScheduleRepository.findDetailedByIds(uniqueScheduleIds)
                .stream()
                .collect(Collectors.toMap(CourseSchedule::getCourseScheduleId, Function.identity()));
        Set<UUID> alreadyLinkedIds = new HashSet<>(
                repository.findLinkedScheduleIdsByCourseIdAndScheduleIds(courseId, uniqueScheduleIds));

        List<CourseScheduleLink> linksToSave = new ArrayList<>(uniqueScheduleIds.size());
        for (UUID scheduleId : uniqueScheduleIds) {
            CourseSchedule schedule = schedulesById.get(scheduleId);
            if (schedule == null) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND);
            }
            if (schedule.getCourse().getCourseId().equals(courseId)) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                        "Không cần liên kết lịch gốc của chính khóa học này.");
            }
            if (schedule.getStatus() != ScheduleStatus.ACTIVE || schedule.getSuccessorScheduleId() != null) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                        "Chỉ có thể liên kết lịch học đang hoạt động và chưa bị thay thế.");
            }
            if (alreadyLinkedIds.contains(scheduleId)) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                        "Lịch học này đã được liên kết với khóa học.");
            }

            linksToSave.add(CourseScheduleLink.builder()
                    .course(course)
                    .courseSchedule(schedule)
                    .sessionType(request.sessionType())
                    .status(ScheduleStatus.ACTIVE)
                    .startDate(request.startDate())
                    .endDate(request.endDate())
                    .build());
        }

        List<CourseScheduleLink> savedLinks = repository.saveAll(linksToSave);
        bumpCrossDomains();
        return savedLinks.stream().map(this::toResponse).toList();
    }

    @Transactional
    public CourseScheduleLinkDTO.Response update(
            UUID courseId, UUID linkId, CourseScheduleLinkDTO.UpdateRequest request) {
        CourseScheduleLink link = repository.findDetailedByCourseIdAndId(courseId, linkId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND,
                        "Course schedule link not found"));
        validateDates(request.startDate(), request.endDate());
        link.setSessionType(request.sessionType());
        link.setStatus(request.status());
        link.setStartDate(request.startDate());
        link.setEndDate(request.endDate());
        CourseScheduleLink saved = repository.save(link);
        bumpCrossDomains();
        return toResponse(saved);
    }

    @Transactional
    public void delete(UUID courseId, UUID linkId) {
        CourseScheduleLink link = repository.findDetailedByCourseIdAndId(courseId, linkId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND,
                        "Course schedule link not found"));
        repository.delete(link);
        bumpCrossDomains();
    }

    @Transactional
    public void deleteMany(UUID courseId, List<UUID> linkIds) {
        Set<UUID> uniqueIds = new LinkedHashSet<>(linkIds);
        List<CourseScheduleLink> links = repository.findAllByCourseIdAndIds(courseId, uniqueIds);
        if (links.size() != uniqueIds.size()) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND,
                    "Course schedule link not found");
        }
        repository.deleteAllInBatch(links);
        bumpCrossDomains();
    }

    private void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Link end date must not precede start date");
        }
    }

    private CourseScheduleLinkDTO.Response toResponse(CourseScheduleLink link) {
        return new CourseScheduleLinkDTO.Response(
                link.getCourseScheduleLinkId(),
                link.getCourse().getCourseId(),
                courseScheduleMapper.toSimpleResponse(link.getCourseSchedule()),
                link.getSessionType(),
                link.getStatus(),
                link.getStartDate(),
                link.getEndDate(),
                link.getCreatedAt(),
                link.getUpdatedAt()
        );
    }

    private void bumpCrossDomains() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                CacheDomain.SCHEDULE,
                CacheDomain.PLAN,
                CacheDomain.COURSE,
                CacheDomain.ENROLLMENT,
                CacheDomain.SESSION
        );
    }
}
