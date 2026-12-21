package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.BookingSource;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.LeaveRequestMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Notification.engine.command.LeaveRequestApprovedCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.command.LeaveRequestRejectedCommand;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LeaveRequestService {
    private static final EnumSet<LeaveRequestStatus> ACTIVE_REQUEST_STATUSES =
            EnumSet.of(LeaveRequestStatus.PENDING, LeaveRequestStatus.APPROVED);

    private final LeaveRequestRepository repository;
    private final LeaveRequestMapper mapper;
    private final PersonRepository personRepository;
    private final ClassSessionRepository classSessionRepository;
    private final StudentEnrollmentRepository enrollmentRepository;
    private final StudentSessionBookingRepository bookingRepository;
    private final SessionAttendanceRepository attendanceRepository;
    private final UserRepository userRepository;
    private final CurrentAccessContextResolver accessContextResolver;
    private final NotificationEngine notificationEngine;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository courseStaffAssignmentRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public PageResponse<LeaveRequestDTO.SimpleResponse> list(LeaveRequestStatus status, Pageable pageable) {
        Sort effectiveSort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : defaultListSort(status);
        Pageable effectivePageable = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                effectiveSort
        );
        var context = accessContextResolver.current();
        if (context.hasUnrestrictedRole()) {
            return PageResponse.of(
                    repository.findAllDetailedByStatus(status, effectivePageable),
                    entity -> withCapabilities(mapper.toSimpleResponse(entity), entity, context)
            );
        }
        boolean includeDependents = context.relationshipType() == RelationshipType.GUARDIAN;
        if (context.activePersonId() == null && (!includeDependents || context.userId() == null)) {
            return PageResponse.of(org.springframework.data.domain.Page.empty(effectivePageable), mapper::toSimpleResponse);
        }
        return PageResponse.of(
                repository.findAllDetailedByStatusAndScope(
                        status, context.userId(), context.activePersonId(), includeDependents, effectivePageable),
                entity -> withCapabilities(mapper.toSimpleResponse(entity), entity, context)
        );
    }

    @Transactional(readOnly = true)
    public LeaveRequestDTO.PendingCountResponse getPendingCount() {
        var context = accessContextResolver.current();
        if (context.hasUnrestrictedRole()) {
            return new LeaveRequestDTO.PendingCountResponse(
                    repository.countByStatus(LeaveRequestStatus.PENDING)
            );
        }
        boolean includeDependents = context.relationshipType() == RelationshipType.GUARDIAN;
        if (context.activePersonId() == null && (!includeDependents || context.userId() == null)) {
            return new LeaveRequestDTO.PendingCountResponse(0L);
        }
        return new LeaveRequestDTO.PendingCountResponse(
                repository.countByStatusAndScope(
                        LeaveRequestStatus.PENDING, context.userId(), context.activePersonId(), includeDependents)
        );
    }

    private Sort defaultListSort(LeaveRequestStatus status) {
        if (status == LeaveRequestStatus.APPROVED || status == LeaveRequestStatus.REJECTED) {
            return Sort.by(Sort.Order.desc("reviewedAt"), Sort.Order.desc("createdAt"));
        }
        return Sort.by(Sort.Order.desc("createdAt"));
    }

    @Transactional(readOnly = true)
    public LeaveRequestDTO.Response get(UUID id) {
        var context = accessContextResolver.current();
        if (context.hasUnrestrictedRole()) {
            LeaveRequest entity = detailed(id);
            return withCapabilities(mapper.toResponse(entity), entity, context);
        }
        boolean includeDependents = context.relationshipType() == RelationshipType.GUARDIAN;
        if (context.activePersonId() == null && (!includeDependents || context.userId() == null)) {
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND);
        }
        LeaveRequest request = repository.findAccessibleDetailedById(
                        id, context.userId(), context.activePersonId(), includeDependents)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND));
        return withCapabilities(mapper.toResponse(request), request, context);
    }

    private LeaveRequestDTO.SimpleResponse withCapabilities(
            LeaveRequestDTO.SimpleResponse base,
            LeaveRequest entity,
            com.dat.ai_receptionist_web.service.Security.access.AccessContext context
    ) {
        return base == null ? null : base.withCapabilities(evaluateCapabilities(entity, context));
    }

    private LeaveRequestDTO.Response withCapabilities(
            LeaveRequestDTO.Response base,
            LeaveRequest entity,
            com.dat.ai_receptionist_web.service.Security.access.AccessContext context
    ) {
        return base == null ? null : base.withCapabilities(evaluateCapabilities(entity, context));
    }

    private LeaveRequestDTO.Capabilities evaluateCapabilities(
            LeaveRequest entity,
            com.dat.ai_receptionist_web.service.Security.access.AccessContext context
    ) {
        boolean unrestricted = context.hasUnrestrictedRole();
        UUID ownerPersonId = entity.getPerson() != null ? entity.getPerson().getPersonId() : null;
        boolean isOwner = ownerPersonId != null && ownerPersonId.equals(context.activePersonId());
        boolean canReview = unrestricted
                || (context.hasPermission(PermissionDefinition.LEAVE_REQUEST_REVIEW.getCode()) && !isOwner);
        boolean canCancel = unrestricted
                || (context.hasPermission(PermissionDefinition.LEAVE_REQUEST_UPDATE.getCode()) && isOwner);
        return new LeaveRequestDTO.Capabilities(canReview, canReview, canCancel);
    }

    @Transactional(readOnly = true)
    public LeaveRequestDTO.MakeupOptionsResponse getMakeupOptions(UUID personId, UUID classSessionId) {
        requireOwnerOrAdmin(personId);
        ClassSession leaveSession = classSessionRepository.findDetailedById(classSessionId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        StudentEnrollment enrollment = resolveEffectiveEnrollment(personId, leaveSession);
        var plan = enrollment.getCoursePurchase().getTrainingPlan();
        var course = plan.getCourse();
        String planLabel = course.getName() + " · " + plan.getDurationMonths() + " tháng";
        SessionType leaveSessionType = leaveSession.getScheduleSnapshot() != null
                ? leaveSession.getScheduleSnapshot().getSessionType()
                : SessionType.STANDARD;

        List<ClassSession> candidates = classSessionRepository.findFutureBookableCandidates(
                LocalDate.now(), enrollment.getEndDate());
        if (candidates.isEmpty()) {
            return new LeaveRequestDTO.MakeupOptionsResponse(
                    enrollment.getStudentEnrollmentId(),
                    course.getCourseId(),
                    course.getName(),
                    planLabel,
                    plan.getDurationMonths(),
                    leaveSessionType,
                    List.of()
            );
        }

        List<StudentSessionBooking> activeBookings = bookingRepository.findReservedByPersonId(personId);
        Map<UUID, Long> bookedCounts = bookingRepository.countBySessionIds(
                        candidates.stream().map(ClassSession::getClassSessionId).toList())
                .stream()
                .collect(Collectors.toMap(
                        StudentSessionBookingRepository.SessionBookingCount::getSessionId,
                        StudentSessionBookingRepository.SessionBookingCount::getBookingCount));

        LocalDateTime now = LocalDateTime.now();
        List<LeaveRequestDTO.MakeupOption> options = candidates.stream()
                .filter(candidate -> isMakeupEligible(
                        enrollment, leaveSession, candidate, activeBookings,
                        bookedCounts.getOrDefault(candidate.getClassSessionId(), 0L), now))
                .map(candidate -> toMakeupOption(
                        candidate, bookedCounts.getOrDefault(candidate.getClassSessionId(), 0L)))
                .toList();

        return new LeaveRequestDTO.MakeupOptionsResponse(
                enrollment.getStudentEnrollmentId(),
                course.getCourseId(),
                course.getName(),
                planLabel,
                plan.getDurationMonths(),
                leaveSessionType,
                options
        );
    }

    @Transactional
    public LeaveRequestDTO.Response create(LeaveRequestDTO.CreateRequest input) {
        requireOwnerOrAdmin(input.personId());
        if (repository.existsByPerson_PersonIdAndClassSession_ClassSessionIdAndPurposeAndStatusIn(
                input.personId(),
                input.classSessionId(),
                input.purpose(),
                ACTIVE_REQUEST_STATUSES
        )) {
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_ALREADY_EXISTS);
        }

        Person person = personRepository.findById(input.personId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        ClassSession leaveSession = classSessionRepository.findDetailedById(input.classSessionId())
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));

        requireBeforeLeaveDeadline(leaveSession);
        StudentEnrollment enrollment = resolveEffectiveEnrollment(input.personId(), leaveSession);

        ClassSession makeupSession = null;
        boolean acceptForfeit = false;
        if (input.makeupClassSessionId() != null) {
            makeupSession = classSessionRepository.findDetailedById(input.makeupClassSessionId())
                    .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
            validateMakeupEligibility(enrollment, leaveSession, makeupSession, input.personId());
        } else {
            if (!Boolean.TRUE.equals(input.acceptForfeit())) {
                throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_FORFEIT_CONFIRMATION_REQUIRED);
            }
            acceptForfeit = true;
        }

        LeaveRequest request = new LeaveRequest();
        request.setPerson(person);
        request.setClassSession(leaveSession);
        request.setStudentEnrollment(enrollment);
        request.setMakeupClassSession(makeupSession);
        request.setAcceptForfeit(acceptForfeit);
        request.setPurpose(input.purpose());
        request.setReason(input.reason().trim());
        request.setStatus(LeaveRequestStatus.PENDING);
        request.setCreatedByUser(currentUser());
        LeaveRequest saved = repository.save(request);
        publishLeaveSubmitted(saved);
        return mapper.toResponse(saved);
    }

    @Transactional
    public LeaveRequestDTO.Response approve(UUID id, String note) {
        LeaveRequest request = pending(id);
        requireReviewer(request);

        StudentEnrollment enrollment = request.getStudentEnrollment();
        if (enrollment != null) {
            lockParticipation(request);
            ClassSession leaveSession = request.getClassSession();
            if (enrollment.getStatus() != StudentEnrollmentStatus.ACTIVE)
                throw new ApiException(TrainingErrorCode.MAKEUP_SOURCE_BOOKING_INVALID);
            if (attendanceRepository.existsByClassSession_ClassSessionIdAndPerson_PersonIdAndAttendanceStatusNot(
                    leaveSession.getClassSessionId(), request.getPerson().getPersonId(), AttendanceStatus.EXCUSED)) {
                throw new ApiException(TrainingErrorCode.MAKEUP_SOURCE_BOOKING_INVALID,
                        "Buổi nghỉ đã có kết quả điểm danh; cần xử lý ngoại lệ trước khi duyệt");
            }
            Optional<StudentSessionBooking> sourceBooking = bookingRepository
                    .findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                            enrollment.getStudentEnrollmentId(),
                            leaveSession.getClassSessionId());
            if (sourceBooking.isPresent() && sourceBooking.get().getStatus() != BookingStatus.RESERVED)
                throw new ApiException(TrainingErrorCode.MAKEUP_SOURCE_BOOKING_INVALID);

            if (request.getMakeupClassSession() != null) {
                ClassSession makeupSession = request.getMakeupClassSession();
                if (bookingRepository.existsByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                        enrollment.getStudentEnrollmentId(), makeupSession.getClassSessionId())) {
                    throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_MAKEUP_UNAVAILABLE,
                            "Buổi học bù đã có booking, kể cả booking đã hủy; cần chọn buổi khác");
                }
                validateMakeupEligibility(
                        enrollment, leaveSession, makeupSession, request.getPerson().getPersonId());

                if (sourceBooking.isEmpty()) bookingRepository.save(StudentSessionBooking.builder()
                        .enrollment(enrollment).classSession(leaveSession).source(BookingSource.RECURRING)
                        .status(BookingStatus.CANCELLED).bookedAt(LocalDateTime.now()).cancelledAt(LocalDateTime.now()).build());

                sourceBooking.filter(b -> b.getStatus() == BookingStatus.RESERVED).ifPresent(b -> {
                    b.setStatus(BookingStatus.CANCELLED);
                    b.setCancelledAt(LocalDateTime.now());
                });

                StudentSessionBooking makeupBooking = StudentSessionBooking.builder()
                        .enrollment(enrollment)
                        .classSession(makeupSession)
                        .leaveRequest(request)
                        .source(BookingSource.MAKEUP)
                        .status(BookingStatus.RESERVED)
                        .bookedAt(LocalDateTime.now())
                        .build();
                bookingRepository.save(makeupBooking);
                recordExcusedAttendanceIfMissing(leaveSession, enrollment, request.getPerson());
            } else if (request.isAcceptForfeit()) {
                if (sourceBooking.isEmpty()) bookingRepository.save(StudentSessionBooking.builder()
                        .enrollment(enrollment).classSession(leaveSession).source(BookingSource.RECURRING)
                        .status(BookingStatus.SETTLED).bookedAt(LocalDateTime.now()).settledAt(LocalDateTime.now()).build());
                sourceBooking.filter(b -> b.getStatus() == BookingStatus.RESERVED).ifPresent(b -> {
                    b.setStatus(BookingStatus.SETTLED);
                    b.setSettledAt(LocalDateTime.now());
                });
                recordExcusedAttendanceIfMissing(leaveSession, enrollment, request.getPerson());
            }
        }

        request.setStatus(LeaveRequestStatus.APPROVED);
        request.setReviewedByUser(currentUser());
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewNote(note);
        if (request.getPerson() != null && request.getPerson().getPersonId() != null) {
            boolean forfeited = request.getMakeupClassSession() == null && request.isAcceptForfeit();
            notificationEngine.publish(LeaveRequestApprovedCommand.from(request, forfeited));
        }
        bumpEnrollmentAndSession();
        return mapper.toResponse(request);
    }

    // Request -> person -> sessions (ordered). Serializes different requests for one
    // person, and capacity checks against recurring booking generation.
    void lockParticipation(LeaveRequest request) {
        personRepository.lockForParticipation(request.getPerson().getPersonId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        var ids = new java.util.ArrayList<UUID>();
        ids.add(request.getClassSession().getClassSessionId());
        if (request.getMakeupClassSession() != null) ids.add(request.getMakeupClassSession().getClassSessionId());
        classSessionRepository.lockParticipationSessions(ids);
    }

    @Transactional
    public LeaveRequestDTO.Response reject(UUID id, String note) {
        LeaveRequestDTO.Response response = reviewWithoutScheduleChange(id, LeaveRequestStatus.REJECTED, note);
        return response;
    }

    @Transactional
    public LeaveRequestDTO.Response cancel(UUID id) {
        LeaveRequest request = pending(id);
        requireOwnerOrAdmin(request.getPerson().getPersonId());
        request.setStatus(LeaveRequestStatus.CANCELLED);
        if (request.getPerson() != null && request.getPerson().getPersonId() != null) {
            Map<String, Object> vars = new java.util.LinkedHashMap<>();
            vars.put("studentName", request.getPerson().getFullName());
            vars.put("leaveLabel", NotificationFormatters.formatSession(request.getClassSession()));
            if (request.getMakeupClassSession() != null) {
                vars.put("makeupLabel", NotificationFormatters.formatSession(request.getMakeupClassSession()));
            }
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("leaveRequestId", request.getLeaveRequestId());
            payload.put("personId", request.getPerson().getPersonId());
            payload.put("classSessionId", request.getClassSession().getClassSessionId());
            payload.put("status", request.getStatus().name());
            if (request.getPurpose() != null) {
                payload.put("purpose", request.getPurpose().name());
            }
            if (request.getMakeupClassSession() != null) {
                payload.put("makeupClassSessionId", request.getMakeupClassSession().getClassSessionId());
            }
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.LEAVE_REQUEST_CANCELLED,
                    request.getPurpose() != null ? request.getPurpose().name() : "LEAVE",
                    request.getLeaveRequestId().toString(),
                    NotificationRecipients.person(request.getPerson().getPersonId()),
                    vars,
                    payload,
                    null
            ));
        }
        bumpEnrollmentAndSession();
        return mapper.toResponse(request);
    }

    private void bumpEnrollmentAndSession() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    private void publishLeaveSubmitted(LeaveRequest request) {
        if (request.getPerson() == null || request.getPerson().getPersonId() == null) {
            return;
        }
        Map<String, Object> vars = new java.util.LinkedHashMap<>();
        vars.put("studentName", request.getPerson().getFullName());
        vars.put("leaveLabel", NotificationFormatters.formatSession(request.getClassSession()));
        if (request.getMakeupClassSession() != null) {
            vars.put("makeupLabel", NotificationFormatters.formatSession(request.getMakeupClassSession()));
        }
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("leaveRequestId", request.getLeaveRequestId());
        payload.put("personId", request.getPerson().getPersonId());
        payload.put("classSessionId", request.getClassSession().getClassSessionId());
        payload.put("status", request.getStatus().name());
        if (request.getPurpose() != null) {
            payload.put("purpose", request.getPurpose().name());
        }
        if (request.getMakeupClassSession() != null) {
            payload.put("makeupClassSessionId", request.getMakeupClassSession().getClassSessionId());
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.LEAVE_REQUEST_SUBMITTED,
                request.getPurpose() != null ? request.getPurpose().name() : "LEAVE",
                request.getLeaveRequestId().toString(),
                NotificationRecipients.permissions("LEAVE_REQUEST_REVIEW"),
                vars,
                payload,
                null
        ));
        if (request.getPurpose() == com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose.EARLY_LEAVE
                && courseStaffAssignmentRepository != null
                && request.getClassSession() != null
                && request.getClassSession().getCourseSchedule() != null) {
            java.util.Set<UUID> coachPersonIds = courseStaffAssignmentRepository
                    .findByCourseSchedule_CourseScheduleId(request.getClassSession().getCourseSchedule().getCourseScheduleId())
                    .stream()
                    .filter(a -> a.getAssignmentStatus() == com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE
                            && a.getStaffPerson() != null
                            && !request.getClassSession().getSessionDate().isBefore(a.getStartDate())
                            && (a.getEndDate() == null || !request.getClassSession().getSessionDate().isAfter(a.getEndDate())))
                    .map(a -> a.getStaffPerson().getPersonId())
                    .collect(java.util.stream.Collectors.toSet());
            if (!coachPersonIds.isEmpty()) {
                notificationEngine.publish(new GenericNotificationCommand(
                        NotificationEventCode.LEAVE_REQUEST_SUBMITTED,
                        "EARLY_LEAVE",
                        request.getLeaveRequestId().toString(),
                        "LR01_COACH:" + request.getLeaveRequestId(),
                        NotificationRecipients.persons(coachPersonIds),
                        vars,
                        payload,
                        null
                ));
            }
        }
    }

    private LeaveRequestDTO.Response reviewWithoutScheduleChange(
            UUID id,
            LeaveRequestStatus status,
            String note
    ) {
        LeaveRequest request = pending(id);
        requireReviewer(request);
        request.setStatus(status);
        request.setReviewedByUser(currentUser());
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewNote(note);
        if (status == LeaveRequestStatus.REJECTED
                && request.getPerson() != null && request.getPerson().getPersonId() != null) {
            notificationEngine.publish(LeaveRequestRejectedCommand.from(request));
        }
        return mapper.toResponse(request);
    }

    private void requireBeforeLeaveDeadline(ClassSession leaveSession) {
        if (!LocalDate.now().isBefore(leaveSession.getSessionDate())) {
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_DEADLINE_PASSED);
        }
    }

    private StudentEnrollment resolveEffectiveEnrollment(UUID personId, ClassSession leaveSession) {
        List<StudentSessionBooking> bookings = bookingRepository
                .findReservedByPersonAndClassSession(personId, leaveSession.getClassSessionId());
        if (!bookings.isEmpty()) {
            StudentEnrollment enrollment = bookings.get(0).getEnrollment();
            if (enrollment.getStatus() == StudentEnrollmentStatus.ACTIVE) {
                return enrollment;
            }
        }
        return enrollmentRepository.findDetailedForAttendanceByPersonAndCourseSchedule(
                        personId,
                        leaveSession.getCourseSchedule().getCourseScheduleId(),
                        leaveSession.getSessionDate())
                .filter(e -> e.getStatus() == StudentEnrollmentStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.MAKEUP_SOURCE_BOOKING_INVALID));
    }

    void validateMakeupEligibility(
            StudentEnrollment enrollment,
            ClassSession leaveSession,
            ClassSession makeupSession,
            UUID personId
    ) {
        List<StudentSessionBooking> activeBookings = bookingRepository.findReservedByPersonId(personId);
        long bookedCount = bookingRepository.countByClassSession_ClassSessionIdAndStatusNot(
                makeupSession.getClassSessionId(), BookingStatus.CANCELLED);
        bookedCount += bookingRepository.countUnmaterializedRecurringParticipants(makeupSession.getClassSessionId());
        if (!isMakeupEligible(enrollment, leaveSession, makeupSession, activeBookings, bookedCount, LocalDateTime.now())) {
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_MAKEUP_UNAVAILABLE);
        }
    }

    private boolean isMakeupEligible(
            StudentEnrollment enrollment,
            ClassSession leaveSession,
            ClassSession candidate,
            List<StudentSessionBooking> activeBookings,
            long bookedCount,
            LocalDateTime now
    ) {
        if (candidate.getClassSessionId().equals(leaveSession.getClassSessionId())) {
            return false;
        }
        if (candidate.getStatus() != SessionStatus.SCHEDULED) {
            return false;
        }
        LocalDateTime candidateStart = LocalDateTime.of(candidate.getSessionDate(), candidate.getStartTime());
        if (!candidateStart.isAfter(now)) {
            return false;
        }
        if (candidate.getSessionDate().isBefore(enrollment.getStartDate())
                || candidate.getSessionDate().isAfter(enrollment.getEndDate())) {
            return false;
        }
        var plan = enrollment.getCoursePurchase() != null ? enrollment.getCoursePurchase().getTrainingPlan() : null;
        if (plan == null || plan.getCourse() == null
                || !plan.getCourse().getCourseId().equals(candidate.getCourse().getCourseId())) {
            return false;
        }
        SessionType leaveType = leaveSession.getScheduleSnapshot() != null
                ? leaveSession.getScheduleSnapshot().getSessionType()
                : SessionType.STANDARD;
        SessionType candidateType = candidate.getScheduleSnapshot() != null
                ? candidate.getScheduleSnapshot().getSessionType()
                : null;
        if (candidateType == null) {
            return false;
        }
        if (leaveType == SessionType.STANDARD && candidateType != SessionType.STANDARD) {
            return false;
        }
        if (leaveType == SessionType.REQUIRED
                && candidateType != SessionType.REQUIRED
                && candidateType != SessionType.STANDARD) {
            return false;
        }
        boolean alreadyEnrolledOnSchedule = enrollment.getSchedules().stream().anyMatch(link ->
                link.getCourseSchedule().getCourseScheduleId()
                        .equals(candidate.getCourseSchedule().getCourseScheduleId())
                        && (link.getEffectiveFrom() == null || !link.getEffectiveFrom().isAfter(candidate.getSessionDate()))
                        && (link.getEffectiveTo() == null || !link.getEffectiveTo().isBefore(candidate.getSessionDate())));
        if (alreadyEnrolledOnSchedule) {
            return false;
        }
        boolean alreadyBookedOrOverlapping = activeBookings.stream().anyMatch(b -> {
            ClassSession s = b.getClassSession();
            if (s.getClassSessionId().equals(candidate.getClassSessionId())) {
                return true;
            }
            return s.getSessionDate().equals(candidate.getSessionDate())
                    && s.getStartTime().isBefore(candidate.getEndTime())
                    && candidate.getStartTime().isBefore(s.getEndTime());
        });
        if (alreadyBookedOrOverlapping) {
            return false;
        }
        if (classSessionRepository.existsPersonalScheduleOverlap(enrollment.getStudentPerson().getPersonId(),
                candidate.getSessionDate(), com.dat.ai_receptionist_web.enums.Core.Weekday.valueOf(candidate.getSessionDate().getDayOfWeek().name()),
                candidate.getStartTime(), candidate.getEndTime(), leaveSession.getCourseSchedule().getCourseScheduleId())) {
            return false;
        }
        return candidate.getCourse().getCapacity() - Math.toIntExact(bookedCount) > 0;
    }

    private LeaveRequestDTO.MakeupOption toMakeupOption(ClassSession session, long bookedCount) {
        int remaining = Math.max(session.getCourse().getCapacity() - Math.toIntExact(bookedCount), 0);
        String locationName = session.getScheduleSnapshot() != null && session.getScheduleSnapshot().getLocation() != null
                ? session.getScheduleSnapshot().getLocation().name()
                : null;
        SessionType sessionType = session.getScheduleSnapshot() != null
                ? session.getScheduleSnapshot().getSessionType()
                : SessionType.STANDARD;
        return new LeaveRequestDTO.MakeupOption(
                session.getClassSessionId(),
                session.getCourse().getCourseId(),
                session.getCourse().getName(),
                session.getSessionDate(),
                session.getStartTime(),
                session.getEndTime(),
                locationName,
                sessionType,
                remaining
        );
    }

    private void recordExcusedAttendanceIfMissing(
            ClassSession leaveSession,
            StudentEnrollment enrollment,
            Person person
    ) {
        if (attendanceRepository.existsByClassSession_ClassSessionIdAndPerson_PersonId(
                leaveSession.getClassSessionId(), person.getPersonId())) {
            return;
        }
        SessionAttendance attendance = SessionAttendance.builder()
                .classSession(leaveSession)
                .person(person)
                .studentEnrollment(enrollment)
                .attendanceStatus(AttendanceStatus.EXCUSED)
                .build();
        attendanceRepository.save(attendance);
    }

    private LeaveRequest pending(UUID id) {
        LeaveRequest request = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND));
        if (request.getStatus() != LeaveRequestStatus.PENDING) {
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_ALREADY_PROCESSED);
        }
        return request;
    }

    private LeaveRequest detailed(UUID id) {
        return repository.findDetailedById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND));
    }

    private void requireReviewer(LeaveRequest request) {
        var context = accessContextResolver.current();
        if (context.hasUnrestrictedRole()) {
            return;
        }
        if (!context.hasPermission(PermissionDefinition.LEAVE_REQUEST_REVIEW.getCode())) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED);
        }
        if (context.activePersonId() == null
                || request.getClassSession() == null
                || request.getClassSession().getCourse() == null
                || courseStaffAssignmentRepository == null) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);
        }
        var assignments = courseStaffAssignmentRepository.findEffectiveAssignmentsForStaffCourseOnDate(
                context.activePersonId(),
                request.getClassSession().getCourse().getCourseId(),
                request.getClassSession().getSessionDate()
        );
        if (assignments.size() > 1) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_AMBIGUOUS);
        }
        if (assignments.isEmpty() || !assignments.getFirst().getAssignmentStatus().allowsPolicyAccess()) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);
        }
    }

    private void requireOwnerOrAdmin(UUID personId) {
        var c = accessContextResolver.current();
        if (!c.hasUnrestrictedRole() && !personId.equals(c.activePersonId())) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED);
        }
    }

    private User currentUser() {
        UUID id = SecurityUtil.getCurrentUserId()
                .orElseThrow(() -> new ApiException(SecurityErrorCode.MISSING_AUTHENTICATED_USER));
        return userRepository.findById(id)
                .orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND));
    }
}
