package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.EnrollmentScheduleChangeRequest;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule;
import com.dat.ai_receptionist_web.dto.Training.EnrollmentScheduleChangeRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleChangeRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.EnrollmentScheduleChangeRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EnrollmentScheduleChangeRequestService {
    private final EnrollmentScheduleChangeRequestRepository repository;
    private final StudentEnrollmentScheduleRepository enrollmentScheduleRepository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final CourseScheduleLinkRepository courseScheduleLinkRepository;
    private final UserRepository userRepository;
    private final CurrentAccessContextResolver accessContextResolver;
    private final CourseParticipationRoleGuard participationRoleGuard;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public List<EnrollmentScheduleChangeRequestDTO.ScheduleOption> options(UUID currentScheduleId, LocalDate effectiveFrom) {
        StudentEnrollmentSchedule current = enrollmentScheduleRepository.findDetailedById(currentScheduleId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        requireOwnerOrAdmin(current);
        if (current.getStudentEnrollment().getCoursePurchase().getTrainingPlan() == null) {
            return List.of();
        }
        var plan = current.getStudentEnrollment().getCoursePurchase().getTrainingPlan();
        UUID planCourseId = plan.getCourse().getCourseId();
        LocalDate endDate = current.getStudentEnrollment().getEndDate();
        var ownCandidates = courseScheduleRepository.findActiveOverlappingByCourseIds(
                List.of(planCourseId), ScheduleStatus.ACTIVE, effectiveFrom, endDate);
        var sharedLinks = courseScheduleLinkRepository.findActiveOverlappingByCourseId(
                planCourseId, ScheduleStatus.ACTIVE, effectiveFrom, endDate);
        java.util.Map<UUID, CourseScheduleLink> linksByScheduleId = sharedLinks.stream()
                .collect(java.util.stream.Collectors.toMap(
                        l -> l.getCourseSchedule().getCourseScheduleId(),
                        l -> l,
                        (left, right) -> left));
        java.util.Map<UUID, CourseSchedule> candidatesById = new java.util.LinkedHashMap<>();
        for (CourseSchedule s : ownCandidates) candidatesById.put(s.getCourseScheduleId(), s);
        for (CourseScheduleLink l : sharedLinks) {
            CourseSchedule s = l.getCourseSchedule();
            candidatesById.putIfAbsent(s.getCourseScheduleId(), s);
        }
        var candidates = new java.util.ArrayList<>(candidatesById.values());
        if (candidates.isEmpty()) return List.of();
        SessionType currentSlot = effectiveSlotType(current);
        var active = enrollmentScheduleRepository.findEffectiveByEnrollmentAndDate(current.getStudentEnrollment().getStudentEnrollmentId(), effectiveFrom);
        var counts = enrollmentScheduleRepository.countEffectiveByScheduleIds(candidates.stream().map(CourseSchedule::getCourseScheduleId).toList(), effectiveFrom).stream()
                .collect(java.util.stream.Collectors.toMap(StudentEnrollmentScheduleRepository.ScheduleEnrollmentCount::getScheduleId,
                        StudentEnrollmentScheduleRepository.ScheduleEnrollmentCount::getEnrollmentCount));
        return candidates.stream().filter(candidate -> isEligible(current, candidate, linksByScheduleId.get(candidate.getCourseScheduleId()),
                        effectiveFrom, active, counts.getOrDefault(candidate.getCourseScheduleId(), 0L)))
                .map(candidate -> toOption(candidate, currentSlot,
                        counts.getOrDefault(candidate.getCourseScheduleId(), 0L))).toList();
    }

    @Transactional
    public EnrollmentScheduleChangeRequestDTO.Response create(EnrollmentScheduleChangeRequestDTO.CreateRequest request) {
        StudentEnrollmentSchedule current = enrollmentScheduleRepository.findDetailedById(request.currentScheduleId())
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        requireOwnerOrAdmin(current);
        CourseSchedule target = courseScheduleRepository.findDetailedByIds(List.of(request.targetCourseScheduleId())).stream()
                .findFirst().orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_SCHEDULE_NOT_FOUND));
        validateChange(current, target, request.effectiveFrom());
        EnrollmentScheduleChangeRequest entity = repository.save(EnrollmentScheduleChangeRequest.builder()
                .currentSchedule(current).targetCourseSchedule(target).effectiveFrom(request.effectiveFrom())
                .note(request.note()).status(EnrollmentScheduleChangeRequestStatus.PENDING)
                .requestedByUser(currentUser()).build());
        publishScheduleChangeSubmitted(entity);
        return response(entity);
    }

    @Transactional
    public EnrollmentScheduleChangeRequestDTO.Response approve(UUID id, EnrollmentScheduleChangeRequestDTO.ReviewRequest request) {
        requireAdmin();
        UUID lockedStudentPersonId = repository.findStudentPersonIdById(id).orElse(null);
        if (lockedStudentPersonId != null) {
            participationRoleGuard.lockPerson(lockedStudentPersonId);
        }
        EnrollmentScheduleChangeRequest entity = pending(id);
        StudentEnrollmentSchedule current = entity.getCurrentSchedule();
        var enrollment = current.getStudentEnrollment();
        UUID actualStudentPersonId = enrollment.getStudentPerson().getPersonId();
        if (!java.util.Objects.equals(lockedStudentPersonId, actualStudentPersonId)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
        }
        validateChange(current, entity.getTargetCourseSchedule(), entity.getEffectiveFrom());
        UUID currentCourseId = current.getCourseSchedule().getCourse().getCourseId();
        UUID targetCourseId = entity.getTargetCourseSchedule().getCourse().getCourseId();
        if (!currentCourseId.equals(targetCourseId)) {
            participationRoleGuard.checkNoStaffConflictForStudent(
                    actualStudentPersonId,
                    List.of(targetCourseId),
                    enrollment.getStartDate(),
                    enrollment.getEndDate(),
                    enrollment.getStatus());
        }
        current.setEffectiveTo(entity.getEffectiveFrom().minusDays(1));
        enrollmentScheduleRepository.save(StudentEnrollmentSchedule.builder()
                .studentEnrollment(enrollment).courseSchedule(entity.getTargetCourseSchedule())
                .slotType(effectiveSlotType(current))
                .effectiveFrom(entity.getEffectiveFrom())
                .effectiveTo(enrollment.getEndDate()).status(EnrollmentScheduleStatus.ACTIVE).build());
        entity.setStatus(EnrollmentScheduleChangeRequestStatus.APPROVED);
        entity.setReviewedByUser(currentUser());
        entity.setReviewedAt(LocalDateTime.now());
        entity.setReviewNote(request == null ? null : request.note());
        publishScheduleChangeReviewed(entity, "APPROVED");
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
        }
        return response(entity);
    }

    @Transactional
    public EnrollmentScheduleChangeRequestDTO.Response reject(UUID id, EnrollmentScheduleChangeRequestDTO.ReviewRequest request) {
        requireAdmin();
        EnrollmentScheduleChangeRequest entity = pending(id);
        entity.setStatus(EnrollmentScheduleChangeRequestStatus.REJECTED);
        entity.setReviewedByUser(currentUser());
        entity.setReviewedAt(LocalDateTime.now());
        entity.setReviewNote(request == null ? null : request.note());
        String note = entity.getReviewNote() != null ? entity.getReviewNote().trim() : "";
        publishScheduleChangeReviewed(entity, note.isEmpty() ? "REJECTED_WITHOUT_NOTE" : "REJECTED_WITH_NOTE");
        return response(entity);
    }

    private void publishScheduleChangeSubmitted(EnrollmentScheduleChangeRequest entity) {
        if (notificationEngine == null || entity.getCurrentSchedule() == null) {
            return;
        }
        var enrollment = entity.getCurrentSchedule().getStudentEnrollment();
        if (enrollment == null || enrollment.getStudentPerson() == null) {
            return;
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.ENROLLMENT_SCHEDULE_CHANGE_SUBMITTED,
                null,
                entity.getEnrollmentScheduleChangeRequestId().toString(),
                "SC01:" + entity.getEnrollmentScheduleChangeRequestId(),
                NotificationRecipients.permissions("LEAVE_REQUEST_REVIEW"),
                java.util.Map.of(
                        "studentName", enrollment.getStudentPerson().getFullName(),
                        "effectiveFromLabel", NotificationFormatters.formatDate(entity.getEffectiveFrom())),
                java.util.Map.of(
                        "enrollmentScheduleChangeRequestId", entity.getEnrollmentScheduleChangeRequestId(),
                        "studentEnrollmentId", enrollment.getStudentEnrollmentId(),
                        "personId", enrollment.getStudentPerson().getPersonId()),
                null
        ));
    }

    private void publishScheduleChangeReviewed(EnrollmentScheduleChangeRequest entity, String variant) {
        if (notificationEngine == null || entity.getCurrentSchedule() == null) {
            return;
        }
        var enrollment = entity.getCurrentSchedule().getStudentEnrollment();
        if (enrollment == null || enrollment.getStudentPerson() == null) {
            return;
        }
        java.util.Map<String, Object> vars = new java.util.LinkedHashMap<>();
        vars.put("studentName", enrollment.getStudentPerson().getFullName());
        vars.put("effectiveFromLabel", NotificationFormatters.formatDate(entity.getEffectiveFrom()));
        if (entity.getReviewNote() != null && !entity.getReviewNote().isBlank()) {
            vars.put("reviewNote", entity.getReviewNote().trim());
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.ENROLLMENT_SCHEDULE_CHANGE_REVIEWED,
                variant,
                entity.getEnrollmentScheduleChangeRequestId().toString(),
                "SC02:" + entity.getEnrollmentScheduleChangeRequestId() + ":" + variant,
                NotificationRecipients.person(enrollment.getStudentPerson().getPersonId()),
                vars,
                java.util.Map.of(
                        "enrollmentScheduleChangeRequestId", entity.getEnrollmentScheduleChangeRequestId(),
                        "studentEnrollmentId", enrollment.getStudentEnrollmentId(),
                        "personId", enrollment.getStudentPerson().getPersonId(),
                        "status", entity.getStatus().name()),
                null
        ));
    }

    private void validateChange(StudentEnrollmentSchedule current, CourseSchedule target, LocalDate effectiveFrom) {
        if (!isEligible(current, target, effectiveFrom)) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
        }
    }

    private SessionType effectiveSlotType(StudentEnrollmentSchedule link) {
        return link.getSlotType() != null ? link.getSlotType() : link.getCourseSchedule().getSessionType();
    }

    private boolean isEligible(StudentEnrollmentSchedule current, CourseSchedule target, LocalDate effectiveFrom) {
        var plan = current.getStudentEnrollment().getCoursePurchase().getTrainingPlan();
        CourseScheduleLink sharedLink = null;
        if (plan != null && !plan.getCourse().getCourseId().equals(target.getCourse().getCourseId())) {
            sharedLink = courseScheduleLinkRepository
                    .findActiveByCourseIdAndScheduleId(plan.getCourse().getCourseId(), target.getCourseScheduleId())
                    .orElse(null);
        }
        return isEligible(current, target, sharedLink, effectiveFrom,
                enrollmentScheduleRepository.findEffectiveByEnrollmentAndDate(current.getStudentEnrollment().getStudentEnrollmentId(), effectiveFrom),
                enrollmentScheduleRepository.findEffectiveByCourseScheduleAndDate(target.getCourseScheduleId(), effectiveFrom).size());
    }

    private boolean isEligible(StudentEnrollmentSchedule current, CourseSchedule target, LocalDate effectiveFrom,
                               List<StudentEnrollmentSchedule> active, long booked) {
        return isEligible(current, target, null, effectiveFrom, active, booked);
    }

    private boolean isEligible(StudentEnrollmentSchedule current, CourseSchedule target, CourseScheduleLink sharedLink,
                               LocalDate effectiveFrom, List<StudentEnrollmentSchedule> active, long booked) {
        var enrollment = current.getStudentEnrollment();
        var plan = enrollment.getCoursePurchase().getTrainingPlan();
        if (current.getCourseSchedule().getCourseScheduleId().equals(target.getCourseScheduleId())
                || effectiveFrom.isBefore(LocalDate.now()) || effectiveFrom.isBefore(enrollment.getStartDate())
                || effectiveFrom.isAfter(enrollment.getEndDate()) || target.getStatus() != ScheduleStatus.ACTIVE
                || (current.getEffectiveFrom() != null && current.getEffectiveFrom().isAfter(effectiveFrom))
                || (current.getEffectiveTo() != null && current.getEffectiveTo().isBefore(effectiveFrom))
                || (current.getCourseSchedule().getEndDate() != null && current.getCourseSchedule().getEndDate().isBefore(effectiveFrom))
                || target.getStartDate().isAfter(effectiveFrom)
                || (target.getEndDate() != null && target.getEndDate().isBefore(enrollment.getEndDate()))
                || plan == null) {
            return false;
        }
        UUID planCourseId = plan.getCourse().getCourseId();
        boolean isOwn = planCourseId.equals(target.getCourse().getCourseId());
        boolean isShared = !isOwn && sharedLink != null
                && planCourseId.equals(sharedLink.getCourse().getCourseId())
                && sharedLink.coversPeriod(effectiveFrom, enrollment.getEndDate());
        if (!isOwn && !isShared) {
            return false;
        }
        SessionType targetEffectiveType = isOwn ? target.getSessionType() : sharedLink.getSessionType();
        if (targetEffectiveType != effectiveSlotType(current)) {
            return false;
        }
        boolean overlaps = active.stream()
                .filter(link -> !link.getStudentEnrollmentScheduleId().equals(current.getStudentEnrollmentScheduleId()))
                .map(StudentEnrollmentSchedule::getCourseSchedule)
                .anyMatch(other -> other.getWeekday() == target.getWeekday()
                        && other.getStartTime().isBefore(target.getEndTime())
                        && target.getStartTime().isBefore(other.getEndTime()));
        return !overlaps && booked < target.getCourse().getCapacity();
    }

    private EnrollmentScheduleChangeRequestDTO.ScheduleOption toOption(CourseSchedule schedule, com.dat.ai_receptionist_web.enums.Catalog.SessionType sessionType, long booked) {
        int remaining = Math.max(schedule.getCourse().getCapacity()
                - Math.toIntExact(booked), 0);
        return new EnrollmentScheduleChangeRequestDTO.ScheduleOption(
                schedule.getCourseScheduleId(), schedule.getCourse().getCourseId(), schedule.getCourse().getName(),
                schedule.getBranch().getName(), schedule.getWeekday().name(), schedule.getStartTime(),
                schedule.getEndTime(), sessionType, remaining);
    }

    private EnrollmentScheduleChangeRequest pending(UUID id) {
        EnrollmentScheduleChangeRequest entity = repository.findDetailedByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_SCHEDULE_NOT_FOUND));
        if (entity.getStatus() != EnrollmentScheduleChangeRequestStatus.PENDING) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT);
        }
        return entity;
    }

    private void requireOwnerOrAdmin(StudentEnrollmentSchedule schedule) {
        var context = accessContextResolver.current();
        if (!context.hasUnrestrictedRole() && !schedule.getStudentEnrollment().getStudentPerson().getPersonId().equals(context.activePersonId())) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED);
        }
    }

    private void requireAdmin() {
        if (!accessContextResolver.current().hasUnrestrictedRole()) throw new ApiException(SecurityErrorCode.ACCESS_DENIED);
    }

    private User currentUser() {
        UUID userId = SecurityUtil.getCurrentUserId().orElseThrow(() -> new ApiException(SecurityErrorCode.MISSING_AUTHENTICATED_USER));
        return userRepository.findById(userId).orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND));
    }

    private EnrollmentScheduleChangeRequestDTO.Response response(EnrollmentScheduleChangeRequest entity) {
        return new EnrollmentScheduleChangeRequestDTO.Response(entity.getEnrollmentScheduleChangeRequestId(),
                entity.getCurrentSchedule().getStudentEnrollment().getStudentEnrollmentId(),
                entity.getCurrentSchedule().getStudentEnrollmentScheduleId(), entity.getTargetCourseSchedule().getCourseScheduleId(),
                entity.getEffectiveFrom(), entity.getNote(), entity.getStatus(), entity.getRequestedByUser().getUserId(),
                entity.getReviewedByUser() == null ? null : entity.getReviewedByUser().getUserId(), entity.getReviewedAt(), entity.getReviewNote());
    }
}
