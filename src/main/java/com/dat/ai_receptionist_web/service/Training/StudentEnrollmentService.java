package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentDTO;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.FinanceErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentMapper;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StudentEnrollmentService {
    private final StudentEnrollmentRepository repository;
    private final PersonFaceImageUrlResolver faceImageUrlResolver;
    private final StudentEnrollmentMapper mapper;
    private final PersonRepository personRepository;
    private final CoursePurchaseRepository coursePurchaseRepository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final CourseScheduleLinkRepository courseScheduleLinkRepository;
    private final StudentEnrollmentScheduleRepository studentEnrollmentScheduleRepository;
    private final CourseScheduleMapper courseScheduleMapper;
    private final PersonCodePolicy personCodePolicy;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final StudentEnrollmentAccessPolicy accessPolicy;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    private final CourseScheduleLearningProgressService courseScheduleLearningProgressService;
    private final CourseParticipationRoleGuard participationRoleGuard;

    @Transactional(readOnly = true)
    public List<PersonDTO.BriefResponse> getStudentPersonsByCourseId(UUID courseId) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        return repository.findAccessibleStudentPersonsByCourseId(courseId, today,
                        context.userId(), context.activePersonId(), scope.unrestricted(),
                        scope.self(), scope.dependents(), scope.assignedCourses()).stream()
                .map(person -> new PersonDTO.BriefResponse(person.getPersonId(), person.getFullName(),
                        person.getGender(), person.getPersonCode(), person.getCurrentBelt(), person.getStatus(),
                        faceImageUrlResolver.resolve(person.getPersonId(), person.getFaceImagePath())))
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentEnrollmentDTO.SimpleResponse> list(
            LocalDate fromDate,
            LocalDate toDate,
            UUID courseId,
            UUID studentPersonId,
            StudentEnrollmentStatus status,
            String search,
            Pageable pageable
    ) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        var enrollments = repository.findAccessible(
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.dependents(),
                scope.assignedCourses(),
                fromDate,
                toDate,
                courseId,
                studentPersonId,
                status,
                search == null ? "" : search.trim(),
                pageable
        );
        Map<UUID, List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse>>
                schedulesByEnrollmentId = getSimpleSchedulesByEnrollmentIds(
                enrollments.getContent().stream()
                        .map(com.dat.ai_receptionist_web.domain.Training.StudentEnrollment::getStudentEnrollmentId)
                        .toList());
        Map<UUID, com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress> progressByScheduleId =
                courseScheduleLearningProgressService.getByCourseScheduleIds(
                schedulesByEnrollmentId.values().stream()
                        .flatMap(List::stream)
                        .map(com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse::courseScheduleId)
                        .toList());
        Map<UUID, List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse>>
                schedulesWithLearningProgressByEnrollmentId =
                withLearningProgress(schedulesByEnrollmentId, progressByScheduleId);
        return PageResponse.of(enrollments, enrollment -> mapper.toSimpleResponse(enrollment,
                schedulesWithLearningProgressByEnrollmentId.getOrDefault(
                        enrollment.getStudentEnrollmentId(), List.of())));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "studentEnrollmentDetail",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':enrollment:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':get:' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#id, #root.target.viewerScopeKey())",
            condition = "@cacheFeatureFlags.isEnabled('training') and #id != null",
            unless = "#result == null"
    )
    public StudentEnrollmentDTO.Response get(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        return mapper.toResponse(repository.findAccessibleById(
                id,
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.dependents(),
                scope.assignedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND)));
    }

    @Transactional
    public StudentEnrollmentDTO.Response create(StudentEnrollmentDTO.CreateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        var studentPerson = personRepository.findById(request.studentPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        personCodePolicy.requireStudent(studentPerson);
        var purchase = coursePurchaseRepository.findById(request.coursePurchaseId())
                .orElseThrow(() -> new ApiException(FinanceErrorCode.COURSE_PURCHASE_NOT_FOUND));
        var schedules = resolveSchedules(purchase, request.courseScheduleIds(), request.startDate(), request.endDate());
        List<UUID> courseIds = schedules.stream()
                .map(link -> link.getCourseSchedule().getCourse().getCourseId())
                .distinct()
                .toList();
        courseIds.forEach(courseId -> accessPolicy.requireCanManageCoursePeriod(
                context, courseId, request.startDate(), request.endDate()));
        participationRoleGuard.assertNoStaffConflictForStudent(
                studentPerson.getPersonId(), courseIds, request.startDate(), request.endDate(), request.status());

        var entity = new com.dat.ai_receptionist_web.domain.Training.StudentEnrollment();
        entity.setStudentPerson(studentPerson);
        entity.setCoursePurchase(purchase);
        entity.setStartDate(request.startDate());
        entity.setEndDate(request.endDate());
        entity.setStatus(request.status());
        entity.replaceSchedules(schedules);
        var saved = repository.save(entity);
        publishEnrollmentStatusChanged(saved);
        bumpEnrollmentCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public StudentEnrollmentDTO.Response update(UUID id, StudentEnrollmentDTO.UpdateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        UUID existingPersonId = repository.findStudentPersonIdById(id).orElse(null);
        participationRoleGuard.lockPersons(java.util.Arrays.asList(existingPersonId, request.studentPersonId()));
        var entity = findManageable(id, context);
        StudentEnrollmentStatus previousStatus = entity.getStatus();
        var studentPerson = personRepository.findById(request.studentPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        personCodePolicy.requireStudent(studentPerson);
        var purchase = coursePurchaseRepository.findById(request.coursePurchaseId())
                .orElseThrow(() -> new ApiException(FinanceErrorCode.COURSE_PURCHASE_NOT_FOUND));
        var schedules = resolveSchedules(purchase, request.courseScheduleIds(), request.startDate(), request.endDate());
        List<UUID> courseIds = schedules.stream()
                .map(link -> link.getCourseSchedule().getCourse().getCourseId())
                .distinct()
                .toList();
        courseIds.forEach(courseId -> accessPolicy.requireCanManageCoursePeriod(
                context, courseId, request.startDate(), request.endDate()));
        participationRoleGuard.checkNoStaffConflictForStudent(
                studentPerson.getPersonId(), courseIds, request.startDate(), request.endDate(), request.status());

        entity.setStudentPerson(studentPerson);
        entity.setCoursePurchase(purchase);
        entity.replaceSchedules(schedules);
        mapper.updateEntity(request, entity);
        var saved = repository.save(entity);
        if (previousStatus != saved.getStatus()) {
            publishEnrollmentStatusChanged(saved);
        }
        bumpEnrollmentCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        var entity = findManageable(id, context);
        StudentEnrollmentStatus previousStatus = entity.getStatus();
        entity.setStatus(StudentEnrollmentStatus.CANCELLED);
        if (previousStatus != StudentEnrollmentStatus.CANCELLED) {
            publishEnrollmentStatusChanged(entity);
        }
        bumpEnrollmentCrossDomains();
    }

    public String viewerScopeKey() {
        if (currentAccessContextResolver == null) {
            return "anon";
        }
        AccessContext context = currentAccessContextResolver.current();
        if (context == null) {
            return "anon";
        }
        return context.userId() + ":" + context.activePersonId() + ":" + context.relationshipType()
                + ":" + context.roleCodes().stream().sorted().collect(Collectors.joining(","))
                + ":" + com.dat.ai_receptionist_web.util.CacheKeys.hash(
                        context.permissionCodes().stream().sorted().toArray());
    }

    private void bumpEnrollmentCrossDomains() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    private void publishEnrollmentStatusChanged(
            com.dat.ai_receptionist_web.domain.Training.StudentEnrollment enrollment) {
        if (notificationEngine == null || enrollment.getStudentPerson() == null
                || enrollment.getStudentPerson().getPersonId() == null || enrollment.getStatus() == null) {
            return;
        }
        String variant = switch (enrollment.getStatus()) {
            case ACTIVE -> "ACTIVE";
            case COMPLETED -> "COMPLETED";
            case EXPIRED -> "EXPIRED";
            case CANCELLED -> "CANCELLED";
            default -> null;
        };
        if (variant == null) {
            return;
        }
        String planLabel = enrollment.getCoursePurchase() != null
                && enrollment.getCoursePurchase().getTrainingPlan() != null
                && enrollment.getCoursePurchase().getTrainingPlan().getCourse() != null
                ? enrollment.getCoursePurchase().getTrainingPlan().getCourse().getName()
                : "Gói tập";
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.ENROLLMENT_STATUS_CHANGED,
                variant,
                enrollment.getStudentEnrollmentId().toString(),
                "EN02:" + enrollment.getStudentEnrollmentId() + ":" + variant,
                NotificationRecipients.person(enrollment.getStudentPerson().getPersonId()),
                Map.of(
                        "studentName", enrollment.getStudentPerson().getFullName(),
                        "planLabel", planLabel),
                Map.of(
                        "studentEnrollmentId", enrollment.getStudentEnrollmentId(),
                        "personId", enrollment.getStudentPerson().getPersonId(),
                        "enrollmentStatus", enrollment.getStatus().name()),
                null
        ));
    }

    private com.dat.ai_receptionist_web.domain.Training.StudentEnrollment findManageable(
            UUID id,
            AccessContext context
    ) {
        TrainingAccessScope scope = accessPolicy.resolveWriteScope(context);
        return repository.findAccessibleById(
                id,
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                false,
                false,
                scope.assignedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
    }

    private LinkedHashSet<com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule> resolveSchedules(
            com.dat.ai_receptionist_web.domain.Finance.CoursePurchase purchase,
            java.util.List<UUID> scheduleIds, LocalDate start, LocalDate end) {
        if (scheduleIds == null || scheduleIds.isEmpty()) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, "At least one course schedule is required");
        }
        LinkedHashSet<UUID> uniqueScheduleIds = new LinkedHashSet<>(scheduleIds);
        Map<UUID, com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule> schedulesById =
                courseScheduleRepository.findDetailedByIds(uniqueScheduleIds).stream()
                        .collect(Collectors.toMap(
                                com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule::getCourseScheduleId,
                                schedule -> schedule));
        if (schedulesById.size() != uniqueScheduleIds.size()) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND);
        }

        UUID planCourseId = purchase != null && purchase.getTrainingPlan() != null
                ? purchase.getTrainingPlan().getCourse().getCourseId()
                : null;
        Map<UUID, com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink> linksByScheduleId =
                planCourseId == null ? Map.of()
                        : courseScheduleLinkRepository.findActiveByCourseIdAndScheduleIds(planCourseId, uniqueScheduleIds).stream()
                                .collect(Collectors.toMap(
                                        l -> l.getCourseSchedule().getCourseScheduleId(),
                                        l -> l,
                                        (left, right) -> left));

        LinkedHashSet<com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule> links = new LinkedHashSet<>();
        for (UUID id : uniqueScheduleIds) {
            var courseSchedule = schedulesById.get(id);
            if (courseSchedule.getStartDate().isAfter(end)
                    || (courseSchedule.getEndDate() != null && courseSchedule.getEndDate().isBefore(start))) {
                throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, "Course schedule does not apply to enrollment period");
            }
            var sharedLink = linksByScheduleId.get(id);
            var slotType = (sharedLink != null && (planCourseId != null && !planCourseId.equals(courseSchedule.getCourse().getCourseId())))
                    ? sharedLink.getSessionType()
                    : courseSchedule.getSessionType();
            links.add(com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule.builder()
                    .courseSchedule(courseSchedule).slotType(slotType).effectiveFrom(start).build());
        }
        return links;
    }

    private Map<UUID, List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse>>
    getSimpleSchedulesByEnrollmentIds(List<UUID> enrollmentIds) {
        if (enrollmentIds.isEmpty()) {
            return Map.of();
        }
        return studentEnrollmentScheduleRepository.findDetailedByStudentEnrollmentIds(enrollmentIds).stream()
                .collect(Collectors.groupingBy(
                        link -> link.getStudentEnrollment().getStudentEnrollmentId(),
                        LinkedHashMap::new,
                        Collectors.mapping(
                                link -> courseScheduleMapper.toSimpleResponse(link.getCourseSchedule()),
                                Collectors.toList())));
    }

    private Map<UUID, List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse>>
    withLearningProgress(
            Map<UUID, List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.SimpleResponse>> schedulesByEnrollmentId,
            Map<UUID, com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO.LearningProgress> progressByScheduleId
    ) {
        return schedulesByEnrollmentId.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey,
                entry -> entry.getValue().stream()
                        .map(schedule -> courseScheduleMapper.withLearningProgress(
                                schedule, progressByScheduleId.get(schedule.courseScheduleId())))
                        .toList(),
                (left, right) -> left,
                LinkedHashMap::new));
    }
}
