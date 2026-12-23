package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentScheduleDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudentEnrollmentScheduleService {
    private final EnrollmentQuotaService quotaService;
    private final StudentEnrollmentRepository studentEnrollmentRepository;
    private final StudentEnrollmentScheduleRepository repository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final CourseScheduleLinkRepository courseScheduleLinkRepository;
    private final StudentEnrollmentScheduleMapper mapper;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final StudentEnrollmentAccessPolicy accessPolicy;
    private final CourseParticipationRoleGuard participationRoleGuard;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public List<StudentEnrollmentScheduleDTO.SimpleResponse> list(UUID enrollmentId) {
        findReadableEnrollment(enrollmentId);
        return repository.findDetailedByStudentEnrollmentId(enrollmentId).stream()
                .map(mapper::toSimpleResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "studentEnrollmentScheduleDetail",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':enrollment:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':scheduleGet:' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#id, #root.target.viewerScopeKey())",
            condition = "@cacheFeatureFlags.isEnabled('training') and #id != null",
            unless = "#result == null"
    )
    public StudentEnrollmentScheduleDTO.Response get(UUID id) {
        StudentEnrollmentSchedule link = findDetailed(id);
        findReadableEnrollment(link.getStudentEnrollment().getStudentEnrollmentId());
        return mapper.toResponse(link);
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "studentEnrollmentScheduleDetail",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':enrollment:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).ENROLLMENT, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':scheduleGetByEnrollment:' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#enrollmentId, #id, #root.target.viewerScopeKey())",
            condition = "@cacheFeatureFlags.isEnabled('training') and #enrollmentId != null and #id != null",
            unless = "#result == null"
    )
    public StudentEnrollmentScheduleDTO.Response get(UUID enrollmentId, UUID id) {
        findReadableEnrollment(enrollmentId);
        return repository.findDetailedByStudentEnrollmentIdAndId(enrollmentId, id)
                .map(mapper::toResponse)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
    }

    @Transactional
    public StudentEnrollmentScheduleDTO.Response create(
            UUID enrollmentId, StudentEnrollmentScheduleDTO.UpsertRequest request) {
        StudentEnrollment enrollment = lockStudentAndFindManageableEnrollment(enrollmentId);
        if (repository.existsByStudentEnrollment_StudentEnrollmentIdAndCourseSchedule_CourseScheduleId(
                enrollmentId, request.courseScheduleId())) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Course schedule is already linked to this enrollment");
        }
        ResolvedSchedule resolved = resolveApplicableSchedule(enrollment, request.courseScheduleId());
        CourseSchedule target = resolved.schedule();
        SessionType slotType = resolved.slotType();
        StudentEnrollmentSchedule link = StudentEnrollmentSchedule.builder()
                .studentEnrollment(enrollment)
                .courseSchedule(target)
                .slotType(slotType)
                .effectiveFrom(enrollment.getStartDate())
                .build();
        long selected = repository.findEffectiveByEnrollmentAndDate(enrollmentId, enrollment.getStartDate()).stream()
                .filter(existing -> effectiveSlotType(existing) == slotType).count();
        if (selected >= quotaService.weeklyQuota(enrollment, enrollment.getStartDate(), slotType))
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, "Weekly quota reached");
        participationRoleGuard.checkNoStaffConflictForStudent(
                enrollment.getStudentPerson().getPersonId(),
                List.of(target.getCourse().getCourseId()),
                enrollment.getStartDate(),
                enrollment.getEndDate(),
                enrollment.getStatus());
        link.setEffectiveTo(enrollment.getEndDate());
        link.setStatus(com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE);
        StudentEnrollmentSchedule saved = repository.save(link);
        bumpEnrollmentCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public StudentEnrollmentScheduleDTO.Response create(StudentEnrollmentScheduleDTO.CreateRequest request) {
        return create(request.studentEnrollmentId(), new StudentEnrollmentScheduleDTO.UpsertRequest(request.courseScheduleId()));
    }

    @Transactional
    public StudentEnrollmentScheduleDTO.Response update(
            UUID enrollmentId, UUID id, StudentEnrollmentScheduleDTO.UpsertRequest request) {
        StudentEnrollment enrollment = lockStudentAndFindManageableEnrollment(enrollmentId);
        StudentEnrollmentSchedule link = repository.findDetailedByStudentEnrollmentIdAndId(enrollmentId, id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        if (!link.getCourseSchedule().getCourseScheduleId().equals(request.courseScheduleId())
                && repository.existsByStudentEnrollment_StudentEnrollmentIdAndCourseSchedule_CourseScheduleId(
                enrollmentId, request.courseScheduleId())) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Course schedule is already linked to this enrollment");
        }
        ResolvedSchedule resolved = resolveApplicableSchedule(enrollment, request.courseScheduleId());
        CourseSchedule target = resolved.schedule();
        if (resolved.slotType() != effectiveSlotType(link))
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
        participationRoleGuard.checkNoStaffConflictForStudent(
                enrollment.getStudentPerson().getPersonId(),
                List.of(target.getCourse().getCourseId()),
                enrollment.getStartDate(),
                enrollment.getEndDate(),
                enrollment.getStatus());
        link.setCourseSchedule(target);
        link.setSlotType(resolved.slotType());
        StudentEnrollmentSchedule saved = repository.save(link);
        bumpEnrollmentCrossDomains();
        return mapper.toResponse(saved);
    }

    @Transactional
    public StudentEnrollmentScheduleDTO.Response update(UUID id, StudentEnrollmentScheduleDTO.UpdateRequest request) {
        UUID enrollmentId = repository.findStudentEnrollmentIdById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        return update(enrollmentId, id,
                new StudentEnrollmentScheduleDTO.UpsertRequest(request.courseScheduleId()));
    }

    @Transactional
    public void delete(UUID enrollmentId, UUID id) {
        findManageableEnrollment(enrollmentId);
        StudentEnrollmentSchedule link = repository.findDetailedByStudentEnrollmentIdAndId(enrollmentId, id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        if (repository.countByStudentEnrollment_StudentEnrollmentId(enrollmentId) <= 1) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "An enrollment must retain at least one course schedule");
        }
        repository.delete(link);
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
                + ":" + context.roleCodes().stream().sorted().collect(java.util.stream.Collectors.joining(","))
                + ":" + com.dat.ai_receptionist_web.util.CacheKeys.hash(
                        context.permissionCodes().stream().sorted().toArray());
    }

    private void bumpEnrollmentCrossDomains() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    @Transactional
    public void delete(UUID id) {
        StudentEnrollmentSchedule link = findDetailed(id);
        delete(link.getStudentEnrollment().getStudentEnrollmentId(), id);
    }

    private StudentEnrollment findReadableEnrollment(UUID enrollmentId) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        return findAccessibleEnrollment(enrollmentId, context, scope);
    }

    private StudentEnrollmentSchedule findDetailed(UUID id) {
        return repository.findDetailedById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
    }

    private StudentEnrollment lockStudentAndFindManageableEnrollment(UUID enrollmentId) {
        UUID lockedStudentPersonId = studentEnrollmentRepository.findStudentPersonIdById(enrollmentId).orElse(null);
        if (lockedStudentPersonId != null) {
            participationRoleGuard.lockPerson(lockedStudentPersonId);
        }
        StudentEnrollment enrollment = findManageableEnrollment(enrollmentId);
        UUID actualStudentPersonId = enrollment.getStudentPerson().getPersonId();
        if (!java.util.Objects.equals(lockedStudentPersonId, actualStudentPersonId)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Enrollment student changed concurrently; please retry");
        }
        return enrollment;
    }

    private StudentEnrollment findManageableEnrollment(UUID enrollmentId) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveWriteScope(context);
        return findAccessibleEnrollment(enrollmentId, context, scope);
    }

    private StudentEnrollment findAccessibleEnrollment(
            UUID enrollmentId, AccessContext context, TrainingAccessScope scope) {
        return studentEnrollmentRepository.findAccessibleById(
                enrollmentId,
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.dependents(),
                scope.assignedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
    }

    private record ResolvedSchedule(CourseSchedule schedule, SessionType slotType) {}

    private SessionType effectiveSlotType(StudentEnrollmentSchedule link) {
        return link.getSlotType() != null ? link.getSlotType() : link.getCourseSchedule().getSessionType();
    }

    private ResolvedSchedule resolveApplicableSchedule(StudentEnrollment enrollment, UUID scheduleId) {
        CourseSchedule schedule = courseScheduleRepository.findDetailedForUsage(List.of(scheduleId)).stream()
                .findFirst()
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        var plan = enrollment.getCoursePurchase().getTrainingPlan();
        if (schedule.getStatus() != com.dat.ai_receptionist_web.enums.Core.ScheduleStatus.ACTIVE || plan == null
                || schedule.getStartDate().isAfter(enrollment.getStartDate())
                || (schedule.getEndDate() != null && schedule.getEndDate().isBefore(enrollment.getEndDate()))) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                    "Course schedule does not apply to enrollment period");
        }
        UUID planCourseId = plan.getCourse().getCourseId();
        if (planCourseId.equals(schedule.getCourse().getCourseId())) {
            return new ResolvedSchedule(schedule, schedule.getSessionType());
        }
        CourseScheduleLink sharedLink = courseScheduleLinkRepository
                .findActiveByCourseIdAndScheduleId(planCourseId, scheduleId)
                .filter(l -> l.coversPeriod(enrollment.getStartDate(), enrollment.getEndDate()))
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,
                        "Course schedule does not apply to enrollment period"));
        return new ResolvedSchedule(schedule, sharedLink.getSessionType());
    }
}
