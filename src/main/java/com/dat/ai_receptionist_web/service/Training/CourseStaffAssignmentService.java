package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.CourseStaffAssignmentMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.CourseStaffAssignmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CourseStaffAssignmentService {
    private final CourseStaffAssignmentRepository repository;
    private final CourseStaffAssignmentMapper mapper;
    private final PersonRepository personRepository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final PersonCodePolicy personCodePolicy;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final CourseStaffAssignmentAccessPolicy accessPolicy;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    private final CourseScheduleLearningProgressService courseScheduleLearningProgressService;
    private final CourseParticipationRoleGuard participationRoleGuard;

    @Transactional(readOnly = true)
    public PageResponse<CourseStaffAssignmentDTO.SimpleResponse> list(
            UUID courseId,
            UUID courseScheduleId,
            UUID staffPersonId,
            Collection<AssignmentType> assignmentTypes,
            LocalDate effectiveOn,
            String search,
            Pageable pageable
    ) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        Collection<AssignmentType> resolvedTypes = assignmentTypes == null || assignmentTypes.isEmpty()
                ? List.of(AssignmentType.values())
                : assignmentTypes;
        boolean filterEffectiveOn = effectiveOn != null;
        LocalDate resolvedEffectiveOn = filterEffectiveOn
                ? effectiveOn
                : LocalDate.of(1970, 1, 1);
        var assignments = repository.findAccessible(
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.managedCourses(),
                courseId,
                courseScheduleId,
                staffPersonId,
                resolvedTypes,
                filterEffectiveOn,
                resolvedEffectiveOn,
                search == null ? "" : search.trim(),
                pageable
        );
        Map<UUID, com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress> progressByScheduleId =
                courseScheduleLearningProgressService.getByCourseScheduleIds(
                assignments.getContent().stream()
                        .map(assignment -> assignment.getCourseSchedule().getCourseScheduleId())
                        .toList());
        return PageResponse.of(assignments, assignment -> mapper.withLearningProgress(
                mapper.toSimpleResponse(assignment),
                progressByScheduleId.get(assignment.getCourseSchedule().getCourseScheduleId())));
    }

    @Transactional(readOnly = true)
    public CourseStaffAssignmentDTO.Response get(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        return mapper.toResponse(findAccessible(id, context, accessPolicy.resolveReadScope(context)));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "courseStaffBrief",
            key = "T(com.dat.ai_receptionist_web.util.CacheKeys).epochKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).STAFF, @cacheEpoch.currentEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).STAFF), 'brief', #root.target.hashScheduleIdsAndDate(#courseScheduleIds, #effectiveDate))",
            condition = "@cacheFeatureFlags.isEnabled('training') and #courseScheduleIds != null and !#courseScheduleIds.isEmpty()",
            unless = "#result == null"
    )
    public Map<UUID, List<CourseStaffAssignmentDTO.BriefResponse>> getEffectiveBriefByCourseScheduleIds(
            Collection<UUID> courseScheduleIds,
            LocalDate effectiveDate
    ) {
        if (courseScheduleIds.isEmpty()) {
            return Map.of();
        }

        Comparator<CourseStaffAssignment> staffOrder = Comparator
                .comparingInt((CourseStaffAssignment assignment) -> assignment.getAssignmentType().ordinal())
                .thenComparing(assignment -> assignment.getStaffPerson().getFullName(),
                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(CourseStaffAssignment::getCourseStaffAssignmentId);

        return repository.findEffectiveByCourseScheduleIdsAndDate(courseScheduleIds, effectiveDate).stream()
                .sorted(Comparator
                        .comparing((CourseStaffAssignment assignment) ->
                                assignment.getCourseSchedule().getCourseScheduleId())
                        .thenComparing(staffOrder))
                .collect(Collectors.groupingBy(
                        assignment -> assignment.getCourseSchedule().getCourseScheduleId(),
                        LinkedHashMap::new,
                        Collectors.mapping(mapper::toBriefResponse, Collectors.toList())
                ));
    }

    @Transactional
    public CourseStaffAssignmentDTO.Response create(CourseStaffAssignmentDTO.CreateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        var courseSchedule = courseScheduleRepository.findDetailedById(request.courseScheduleId())
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        accessPolicy.requireCanManagePeriod(
                context, courseSchedule.getCourse().getCourseId(), request.startDate(), request.endDate());
        validateAssignment(request.courseScheduleId(), request.assignmentType(), request.startDate(),
                request.endDate(), request.assignmentStatus(), null, courseSchedule.getStartDate(), courseSchedule.getEndDate());
        CourseStaffAssignment entity = new CourseStaffAssignment();
        var staffPerson = personRepository.findById(request.staffPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        personCodePolicy.requireSystemEmployee(staffPerson);
        participationRoleGuard.assertNoStudentConflictForStaff(
                staffPerson.getPersonId(),
                List.of(courseSchedule.getCourse().getCourseId()),
                request.startDate(),
                request.endDate(),
                request.assignmentStatus());
        entity.setStaffPerson(staffPerson);
        entity.setCourseSchedule(courseSchedule);
        entity.setAssignmentType(request.assignmentType());
        entity.setStartDate(request.startDate());
        entity.setEndDate(request.endDate());
        entity.setAssignmentStatus(request.assignmentStatus());
        entity.setNote(request.note());
        CourseStaffAssignment saved = repository.save(entity);
        publishStaffAssignmentEvent(NotificationEventCode.STAFF_ASSIGNMENT_CREATED, null, saved);
        bumpStaffCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public List<CourseStaffAssignmentDTO.Response> createBatch(CourseStaffAssignmentDTO.BatchCreateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        var staffPerson = personRepository.findById(request.staffPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        personCodePolicy.requireSystemEmployee(staffPerson);

        Set<UUID> uniqueScheduleIds = new LinkedHashSet<>(request.courseScheduleIds());
        Set<UUID> distinctCourseIds = new LinkedHashSet<>();
        List<CourseStaffAssignment> toSave = new ArrayList<>(uniqueScheduleIds.size());

        for (UUID courseScheduleId : uniqueScheduleIds) {
            var courseSchedule = courseScheduleRepository.findDetailedById(courseScheduleId)
                    .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
            UUID courseId = courseSchedule.getCourse().getCourseId();
            distinctCourseIds.add(courseId);
            accessPolicy.requireCanManagePeriod(
                    context, courseId, request.startDate(), request.endDate());
            validateAssignment(courseScheduleId, request.assignmentType(), request.startDate(),
                    request.endDate(), request.assignmentStatus(), null,
                    courseSchedule.getStartDate(), courseSchedule.getEndDate());

            CourseStaffAssignment entity = new CourseStaffAssignment();
            entity.setStaffPerson(staffPerson);
            entity.setCourseSchedule(courseSchedule);
            entity.setAssignmentType(request.assignmentType());
            entity.setStartDate(request.startDate());
            entity.setEndDate(request.endDate());
            entity.setAssignmentStatus(request.assignmentStatus());
            entity.setNote(request.note());
            toSave.add(entity);
        }

        participationRoleGuard.assertNoStudentConflictForStaff(
                staffPerson.getPersonId(),
                distinctCourseIds,
                request.startDate(),
                request.endDate(),
                request.assignmentStatus());

        List<CourseStaffAssignment> saved = repository.saveAll(toSave);
        for (CourseStaffAssignment assignment : saved) {
            publishStaffAssignmentEvent(NotificationEventCode.STAFF_ASSIGNMENT_CREATED, null, assignment);
        }
        bumpStaffCrossDomains();
        return saved.stream().map(mapper::toResponse).toList();
    }

    @Transactional
    public CourseStaffAssignmentDTO.Response update(UUID id, CourseStaffAssignmentDTO.UpdateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        UUID existingStaffPersonId = repository.findStaffPersonIdById(id).orElse(null);
        participationRoleGuard.lockPersons(java.util.Arrays.asList(existingStaffPersonId, request.staffPersonId()));
        var entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        var courseSchedule = courseScheduleRepository.findDetailedById(request.courseScheduleId())
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        accessPolicy.requireCanManagePeriod(
                context, courseSchedule.getCourse().getCourseId(), request.startDate(), request.endDate());
        validateAssignment(request.courseScheduleId(), request.assignmentType(), request.startDate(),
                request.endDate(), request.assignmentStatus(), id, courseSchedule.getStartDate(), courseSchedule.getEndDate());
        var staffPerson = personRepository.findById(request.staffPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        personCodePolicy.requireSystemEmployee(staffPerson);
        participationRoleGuard.checkNoStudentConflictForStaff(
                staffPerson.getPersonId(),
                List.of(courseSchedule.getCourse().getCourseId()),
                request.startDate(),
                request.endDate(),
                request.assignmentStatus());
        entity.setStaffPerson(staffPerson);
        entity.setCourseSchedule(courseSchedule);
        mapper.updateEntity(request, entity);
        CourseStaffAssignment saved = repository.save(entity);
        String variant = switch (saved.getAssignmentStatus()) {
            case CANCELLED -> "CANCELLED";
            case SUSPENDED -> "SUSPENDED";
            default -> "UPDATED";
        };
        publishStaffAssignmentEvent(NotificationEventCode.STAFF_ASSIGNMENT_CHANGED, variant, saved);
        bumpStaffCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public CourseStaffAssignmentDTO.Response end(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        UUID lockedStaffPersonId = repository.findStaffPersonIdById(id).orElse(null);
        if (lockedStaffPersonId != null) {
            participationRoleGuard.lockPerson(lockedStaffPersonId);
        }
        var entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        UUID actualStaffPersonId = entity.getStaffPerson().getPersonId();
        if (!java.util.Objects.equals(lockedStaffPersonId, actualStaffPersonId)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Staff assignment owner changed concurrently; please retry");
        }
        var courseSchedule = entity.getCourseSchedule();
        LocalDate endDate = LocalDate.now();
        if (endDate.isBefore(entity.getStartDate())) {
            endDate = entity.getStartDate();
        }
        if (courseSchedule.getEndDate() != null && endDate.isAfter(courseSchedule.getEndDate())) {
            endDate = courseSchedule.getEndDate();
        }
        accessPolicy.requireCanManagePeriod(
                context, courseSchedule.getCourse().getCourseId(), entity.getStartDate(), endDate);
        participationRoleGuard.checkNoStudentConflictForStaff(
                actualStaffPersonId,
                List.of(courseSchedule.getCourse().getCourseId()),
                entity.getStartDate(),
                endDate,
                CourseStaffAssignmentStatus.ENDED);
        entity.setEndDate(endDate);
        entity.setAssignmentStatus(CourseStaffAssignmentStatus.ENDED);
        CourseStaffAssignment saved = repository.save(entity);
        bumpStaffCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        var entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        accessPolicy.requireCanManagePeriod(
                context, entity.getCourseSchedule().getCourse().getCourseId(), entity.getStartDate(), entity.getEndDate());
        repository.delete(entity);
        bumpStaffCrossDomains();
    }

    public String hashScheduleIdsAndDate(Collection<UUID> ids, LocalDate effectiveDate) {
        if (ids == null || ids.isEmpty()) {
            return "empty";
        }
        String joined = ids.stream()
                .filter(java.util.Objects::nonNull)
                .map(UUID::toString)
                .sorted()
                .collect(Collectors.joining(","));
        return com.dat.ai_receptionist_web.util.CacheKeys.hash(joined, effectiveDate);
    }

    private void bumpStaffCrossDomains() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                CacheDomain.STAFF,
                CacheDomain.SCHEDULE,
                CacheDomain.SESSION,
                CacheDomain.ENROLLMENT
        );
    }

    private CourseStaffAssignment findAccessible(
            UUID id,
            AccessContext context,
            TrainingAccessScope scope
    ) {
        return repository.findAccessibleById(
                id,
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.managedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_FOUND));
    }

    private void publishStaffAssignmentEvent(
            NotificationEventCode code, String variant, CourseStaffAssignment assignment) {
        if (notificationEngine == null || assignment.getStaffPerson() == null
                || assignment.getStaffPerson().getPersonId() == null) {
            return;
        }
        var cs = assignment.getCourseSchedule();
        String courseName = cs != null && cs.getCourse() != null ? cs.getCourse().getName() : "Khóa học";
        String scheduleLabel = cs != null && cs.getWeekday() != null
                ? cs.getWeekday().name() + " " + cs.getStartTime()
                : NotificationFormatters.formatDate(assignment.getStartDate());
        java.util.Map<String, Object> vars = new java.util.LinkedHashMap<>();
        vars.put("courseName", courseName);
        vars.put("scheduleLabel", scheduleLabel);
        String assignmentLabel = assignment.getAssignmentType() != null ? assignment.getAssignmentType().name() : "";
        vars.put("assignmentTypeLabel", assignmentLabel);
        vars.put("assignmentLabel", assignmentLabel);
        vars.put("startDateLabel", NotificationFormatters.formatDate(assignment.getStartDate()));
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("courseStaffAssignmentId", assignment.getCourseStaffAssignmentId());
        payload.put("personId", assignment.getStaffPerson().getPersonId());
        if (cs != null) {
            payload.put("courseScheduleId", cs.getCourseScheduleId());
        }
        notificationEngine.publish(new GenericNotificationCommand(
                code,
                variant,
                assignment.getCourseStaffAssignmentId().toString(),
                code.name() + ":" + assignment.getCourseStaffAssignmentId() + (variant != null ? ":" + variant : ""),
                NotificationRecipients.person(assignment.getStaffPerson().getPersonId()),
                vars,
                payload,
                null
        ));
    }

    private void validateAssignment(
            UUID courseScheduleId,
            AssignmentType assignmentType,
            LocalDate startDate,
            LocalDate endDate,
            CourseStaffAssignmentStatus assignmentStatus,
            UUID excludeId,
            LocalDate scheduleStartDate,
            LocalDate scheduleEndDate
    ) {
        if ((endDate != null && endDate.isBefore(startDate))
                || startDate.isBefore(scheduleStartDate)
                || (scheduleEndDate != null && endDate != null && endDate.isAfter(scheduleEndDate))
                || (assignmentStatus == CourseStaffAssignmentStatus.ENDED && endDate == null)) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_PERIOD_INVALID);
        }
        if (assignmentType == AssignmentType.PRIMARY_COACH
                && repository.existsOverlappingPrimaryAssignment(courseScheduleId, startDate, endDate, excludeId)) {
            throw new ApiException(TrainingErrorCode.PRIMARY_COACH_ASSIGNMENT_CONFLICT);
        }
    }
}
