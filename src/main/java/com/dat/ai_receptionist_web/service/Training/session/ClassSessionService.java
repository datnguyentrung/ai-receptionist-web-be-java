package com.dat.ai_receptionist_web.service.Training.session;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.ClassSessionScheduleSnapshot;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CoachTimesheetRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClassSessionService {
    private final ClassSessionRepository repository;
    private final ClassSessionMapper mapper;
    private final CourseRepository courseRepository;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final ClassSessionAccessPolicy accessPolicy;
    private final CourseStaffAssignmentRepository courseStaffAssignmentRepository;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;

    @Autowired(required = false)
    private CoachTimesheetRepository coachTimesheetRepository;

    @Autowired(required = false)
    private TrialRegistrationRepository trialRegistrationRepository;

    @Autowired(required = false)
    private CourseScheduleRepository courseScheduleRepository;

    @Autowired(required = false)
    private StudentEnrollmentRepository studentEnrollmentRepository;

    @Autowired(required = false)
    private PersonFaceImageUrlResolver personFaceImageUrlResolver;

    @Autowired(required = false)
    private BranchRepository branchRepository;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository bookingRepository;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository leaveRequestRepository;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Core.PersonRepository personRepository;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    private final SessionAttendanceRepository sessionAttendanceRepository;

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "classSessionList",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':session:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SESSION, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':list:' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable), #root.target.viewerScopeKey())",
            condition = "@cacheFeatureFlags.isEnabled('training') and #pageable != null and #pageable.isPaged() and #pageable.pageNumber <= 5",
            unless = "#result == null"
    )
    public PageResponse<ClassSessionDTO.SimpleResponse> list(Pageable pageable) {
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        Page<ClassSession> sessions = repository.findAccessible(context.activePersonId(), scope.unrestricted(), pageable);
        Map<SessionPrimaryCoachKey, Person> primaryCoachBySessionKey = getPrimaryCoaches(sessions.getContent());
        return PageResponse.of(
                sessions,
                session -> mapper.toSimpleResponse(
                        session,
                        primaryCoachBySessionKey.get(SessionPrimaryCoachKey.of(session)))
        );
    }

    @Transactional(readOnly = true)
    public ClassSessionDTO.Response get(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession session = findAccessible(id, context, accessPolicy.resolveReadScope(context));
        ClassSessionRepository.LearningProgressRow progress =
                repository.findLearningProgressByCourseScheduleId(
                        session.getCourseSchedule().getCourseScheduleId());
        ClassSessionDTO.Response base = mapper.toResponse(session, toLearningProgress(progress));
        if (base == null) {
            return null;
        }
        boolean operationalRecords = hasOperationalRecords(id);
        boolean dependentData = operationalRecords || hasNonOperationalDependentData(id);
        ClassSessionDTO.Capabilities capabilities = evaluateCapabilities(context, session, dependentData);
        return base.withDetails(operationalRecords, dependentData, capabilities);
    }

    @Transactional(readOnly = true)
    public ClassSessionDTO.EvaluationResponse getEvaluation(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession session = findAccessible(id, context, accessPolicy.resolveReadScope(context));
        List<ClassSessionDTO.EvaluationStudent> students = new ArrayList<>();
        students.addAll(sessionAttendanceRepository.findClassSessionEvaluationRows(
                        session.getClassSessionId(),
                        session.getCourse().getCourseId(),
                        session.getSessionDate())
                .stream()
                .map(this::toEvaluationStudent)
                .toList());
        students.addAll(sessionAttendanceRepository.findMakeupClassSessionEvaluationRows(
                        session.getClassSessionId())
                .stream()
                .map(this::toMakeupEvaluationStudent)
                .toList());
        students.sort(Comparator.comparing(
                student -> student.studentPerson().fullName(),
                String.CASE_INSENSITIVE_ORDER));
        return new ClassSessionDTO.EvaluationResponse(
                mapper.toSimpleResponse(session, null),
                students
        );
    }

    @Transactional
    public ClassSessionDTO.Response create(ClassSessionDTO.CreateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        Course course = courseRepository.findById(request.courseId())
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
        if (course.getStatus() != CourseStatus.ACTIVE) {
            throw new ApiException(TrainingErrorCode.COURSE_NOT_ACTIVE);
        }
        accessPolicy.requireCanManage(context, request.courseId(), request.sessionDate());

        CourseSchedule courseSchedule = null;
        Branch branch;
        LocalTime startTime = request.startTime();
        LocalTime endTime = request.endTime();
        if (request.courseScheduleId() != null && courseScheduleRepository != null) {
            courseSchedule = courseScheduleRepository.findById(request.courseScheduleId())
                    .orElseThrow(() -> new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                            "CourseSchedule not found"));
            if (courseSchedule.getCourse() != null
                    && !courseSchedule.getCourse().getCourseId().equals(course.getCourseId())) {
                throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                        "Lịch học không thuộc khóa học đã chọn");
            }
            if (courseSchedule.getWeekday() != null
                    && !java.util.Objects.equals(
                            java.time.DayOfWeek.valueOf(courseSchedule.getWeekday().name()).getValue(),
                            request.sessionDate().getDayOfWeek().getValue())) {
                throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                        "Ngày tập không khớp thứ của lịch học đã chọn");
            }
            branch = courseSchedule.getBranch();
            if (request.branchId() != null && branch != null
                    && !java.util.Objects.equals(branch.getBranchId(), request.branchId())) {
                throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                        "Chi nhánh không khớp với lịch học đã chọn");
            }
            if (startTime == null) {
                startTime = courseSchedule.getStartTime();
            }
            if (endTime == null) {
                endTime = courseSchedule.getEndTime();
            }
        } else {
            if (startTime == null || endTime == null) {
                throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                        "startTime and endTime are required when courseScheduleId is not provided");
            }
            if (request.branchId() == null || branchRepository == null) {
                throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                        "branchId is required when courseScheduleId is not provided");
            }
            branch = branchRepository.findById(request.branchId())
                    .orElseThrow(() -> new ApiException(CoreErrorCode.BRANCH_NOT_FOUND));
        }

        validateTime(startTime, endTime);
        validateNoBranchTimeOverlap(
                branch.getBranchId(), request.sessionDate(), startTime, endTime, null);
        if (request.sessionDate().isBefore(LocalDate.now())) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Cannot create a class session in the past");
        }

        List<CourseStaffAssignment> activeStaff = courseStaffAssignmentRepository
                .findEffectiveStaffByCourseIdsAndDate(
                        List.of(request.courseId()),
                        java.util.EnumSet.allOf(com.dat.ai_receptionist_web.enums.Training.AssignmentType.class),
                        request.sessionDate());
        if (request.coachPersonIds() != null && request.coachPersonIds().isEmpty()) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Phải chọn ít nhất một huấn luyện viên");
        }
        if (request.coachPersonIds() == null && activeStaff.isEmpty()) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể tạo buổi học rỗng: khóa học chưa có huấn luyện viên phụ trách");
        }
        if (request.studentEnrollmentIds() != null && request.studentEnrollmentIds().isEmpty()) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Phải chọn ít nhất một học viên đang theo học");
        }

        List<StudentEnrollment> targetEnrollments = resolveTargetEnrollments(request);
        if (studentEnrollmentRepository != null && targetEnrollments.isEmpty()) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể tạo buổi học rỗng: khóa học chưa có học viên đang theo học");
        }

        ClassSessionScheduleSnapshot snapshot = courseSchedule != null
                ? ClassSessionScheduleSnapshot.from(courseSchedule)
                : ClassSessionScheduleSnapshot.forAdHocSession(course, branch, request.sessionDate());

        ClassSession entity = ClassSession.builder()
                .course(course)
                .courseSchedule(courseSchedule)
                .branch(branch)
                .scheduleSnapshot(snapshot)
                .sessionDate(request.sessionDate())
                .status(request.status())
                .attendanceClosed(false)
                .attendanceReopenedUntil(null)
                .startTime(startTime)
                .endTime(endTime)
                .note(request.note())
                .build();
        ClassSession saved = repository.save(entity);

        createBookingsForEnrollments(saved, targetEnrollments);
        publishSessionCreated(saved, targetEnrollments, activeStaff, context.activePersonId());
        bumpSessionDomain();

        return mapper.toResponse(saved);
    }

    private List<StudentEnrollment> resolveTargetEnrollments(ClassSessionDTO.CreateRequest request) {
        if (studentEnrollmentRepository == null) {
            return List.of();
        }
        if (request.studentEnrollmentIds() != null && !request.studentEnrollmentIds().isEmpty()) {
            return studentEnrollmentRepository.findAllById(request.studentEnrollmentIds());
        }
        return studentEnrollmentRepository.findActiveEnrollmentsForCourseOnDate(
                request.courseId(), request.sessionDate());
    }

    private void createBookingsForEnrollments(ClassSession session, List<StudentEnrollment> enrollments) {
        if (bookingRepository == null || enrollments.isEmpty()) {
            return;
        }
        for (StudentEnrollment enrollment : enrollments) {
            if (!bookingRepository.existsByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                    enrollment.getStudentEnrollmentId(), session.getClassSessionId())) {
                bookingRepository.save(StudentSessionBooking.builder()
                        .enrollment(enrollment)
                        .classSession(session)
                        .status(BookingStatus.RESERVED)
                        .build());
            }
        }
    }

    private void publishSessionCreated(
            ClassSession session,
            List<StudentEnrollment> enrollments,
            List<CourseStaffAssignment> staff,
            UUID creatorPersonId
    ) {
        if (notificationEngine == null) {
            return;
        }
        Set<UUID> recipients = new java.util.LinkedHashSet<>();
        for (StudentEnrollment e : enrollments) {
            if (e.getStudentPerson() != null) {
                recipients.add(e.getStudentPerson().getPersonId());
            }
        }
        for (CourseStaffAssignment s : staff) {
            if (s.getStaffPerson() != null) {
                recipients.add(s.getStaffPerson().getPersonId());
            }
        }
        if (creatorPersonId != null) {
            recipients.add(creatorPersonId);
        }
        if (recipients.isEmpty()) {
            return;
        }
        String courseName = session.getCourse() != null ? session.getCourse().getName() : "Khóa học";
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.CLASS_SESSION_CREATED,
                null,
                session.getClassSessionId().toString(),
                "TR01:" + session.getClassSessionId(),
                NotificationRecipients.persons(recipients),
                Map.of(
                        "courseName", courseName,
                        "sessionLabel", NotificationFormatters.formatSession(session)),
                Map.of(
                        "classSessionId", session.getClassSessionId(),
                        "courseId", session.getCourse().getCourseId(),
                        "status", session.getStatus().name()),
                null));
    }

    @Transactional
    public ClassSessionDTO.Response update(UUID id,
                                           ClassSessionDTO.UpdateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        requireMutable(entity);
        if (!entity.getCourse().getCourseId().equals(request.courseId())) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Course of a class session cannot be changed");
        }
        accessPolicy.requireCanManage(context, request.courseId(), request.sessionDate());
        validateTime(request.startTime(), request.endTime());
        if (entity.getBranch() != null && entity.getBranch().getBranchId() != null) {
            validateNoBranchTimeOverlap(
                    entity.getBranch().getBranchId(),
                    request.sessionDate(),
                    request.startTime(),
                    request.endTime(),
                    entity.getClassSessionId());
        }
        SessionStatus oldStatus = entity.getStatus();
        LocalDate oldDate = entity.getSessionDate();
        LocalTime oldStart = entity.getStartTime();
        LocalTime oldEnd = entity.getEndTime();
        boolean scheduleFieldsChanged = !java.util.Objects.equals(oldDate, request.sessionDate())
                || !java.util.Objects.equals(oldStart, request.startTime())
                || !java.util.Objects.equals(oldEnd, request.endTime());
        if (scheduleFieldsChanged && hasOperationalRecords(id)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể thay đổi ngày/giờ vì buổi học đã có dữ liệu điểm danh hoặc chấm công HLV");
        }
        String oldLocation = entity.getScheduleSnapshot() != null && entity.getScheduleSnapshot().getLocation() != null
                ? entity.getScheduleSnapshot().getLocation().name() : null;
        mapper.updateEntity(request, entity);
        entity.setScheduleSnapshot(entity.getCourseSchedule() != null
                ? ClassSessionScheduleSnapshot.from(entity.getCourseSchedule())
                : ClassSessionScheduleSnapshot.forAdHocSession(
                        entity.getCourse(), entity.getBranch(), request.sessionDate()));
        ClassSession saved = repository.save(entity);
        if (saved.getStatus() != oldStatus
                && (saved.getStatus() == SessionStatus.CANCELLED || saved.getStatus() == SessionStatus.POSTPONED)) {
            publishSessionStatusChanged(saved, saved.getStatus().name());
            if (saved.getStatus() == SessionStatus.CANCELLED) {
                publishMakeupSessionAffected(saved);
            }
        }
        String newLocation = saved.getScheduleSnapshot() != null && saved.getScheduleSnapshot().getLocation() != null
                ? saved.getScheduleSnapshot().getLocation().name() : null;
        boolean timeChanged = !java.util.Objects.equals(oldDate, saved.getSessionDate())
                || !java.util.Objects.equals(oldStart, saved.getStartTime())
                || !java.util.Objects.equals(oldEnd, saved.getEndTime());
        boolean locationChanged = !java.util.Objects.equals(oldLocation, newLocation);
        if (timeChanged || locationChanged) {
            String variant = (timeChanged && locationChanged) ? "TIME_AND_LOCATION_CHANGED"
                    : (timeChanged ? "TIME_CHANGED" : "LOCATION_CHANGED");
            publishSessionDetailsChanged(saved, variant);
        }
        bumpSessionDomain();
        return mapper.toResponse(saved);
    }

    private boolean hasOperationalRecords(UUID sessionId) {
        boolean hasAttendance = sessionAttendanceRepository != null
                && sessionAttendanceRepository.existsByClassSession_ClassSessionId(sessionId);
        boolean hasTimesheet = coachTimesheetRepository != null
                && coachTimesheetRepository.existsByClassSession_ClassSessionId(sessionId);
        return hasAttendance || hasTimesheet;
    }

    private boolean hasNonOperationalDependentData(UUID sessionId) {
        return (bookingRepository != null && bookingRepository.existsByClassSession_ClassSessionId(sessionId))
                || (leaveRequestRepository != null
                && leaveRequestRepository.existsByClassSession_ClassSessionIdOrMakeupClassSession_ClassSessionId(
                sessionId, sessionId))
                || (trialRegistrationRepository != null
                && trialRegistrationRepository.existsByClassSession_ClassSessionId(sessionId));
    }

    @Transactional
    public void delete(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        accessPolicy.requireCanManage(context, entity.getCourse().getCourseId(), entity.getSessionDate());
        ensureNoDependentData(id);
        publishSessionStatusChanged(entity, "CANCELLED");
        publishMakeupSessionAffected(entity);
        repository.delete(entity);
        bumpSessionDomain();
    }

    private void ensureNoDependentData(UUID sessionId) {
        if (sessionAttendanceRepository != null
                && sessionAttendanceRepository.existsByClassSession_ClassSessionId(sessionId)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể xóa buổi học vì vẫn còn dữ liệu điểm danh (SessionAttendance)");
        }
        if (bookingRepository != null
                && bookingRepository.existsByClassSession_ClassSessionId(sessionId)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể xóa buổi học vì vẫn còn lượt đặt chỗ của học viên (StudentSessionBooking)");
        }
        if (coachTimesheetRepository != null
                && coachTimesheetRepository.existsByClassSession_ClassSessionId(sessionId)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể xóa buổi học vì vẫn còn dữ liệu chấm công HLV (CoachTimesheet)");
        }
        if (leaveRequestRepository != null
                && leaveRequestRepository.existsByClassSession_ClassSessionIdOrMakeupClassSession_ClassSessionId(
                        sessionId, sessionId)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể xóa buổi học vì vẫn còn đơn xin nghỉ/học bù liên quan (LeaveRequest)");
        }
        if (trialRegistrationRepository != null
                && trialRegistrationRepository.existsByClassSession_ClassSessionId(sessionId)) {
            throw new ApiException(
                    TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Không thể xóa buổi học vì vẫn còn đăng ký học thử liên quan (TrialRegistration)");
        }
    }

    private void publishMakeupSessionAffected(ClassSession session) {
        if (notificationEngine == null || leaveRequestRepository == null) {
            return;
        }
        var affected = leaveRequestRepository.findByMakeupSessionIdAndStatus(
                session.getClassSessionId(),
                com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus.APPROVED);
        for (var lr : affected) {
            if (lr.getPerson() == null) continue;
            UUID personId = lr.getPerson().getPersonId();
            String makeupLabel = NotificationFormatters.formatSession(session);
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.MAKEUP_SESSION_AFFECTED,
                    null,
                    lr.getLeaveRequestId().toString(),
                    "LR06:" + lr.getLeaveRequestId() + ":" + session.getClassSessionId(),
                    NotificationRecipients.person(personId),
                    Map.of(
                            "makeupLabel", makeupLabel,
                            "studentName", lr.getPerson().getFullName()),
                    Map.of(
                            "leaveRequestId", lr.getLeaveRequestId(),
                            "personId", personId,
                            "classSessionId", lr.getClassSession() != null ? lr.getClassSession().getClassSessionId() : session.getClassSessionId(),
                            "status", lr.getStatus().name(),
                            "makeupClassSessionId", session.getClassSessionId()),
                    null));
        }
    }

    private void publishSessionStatusChanged(ClassSession session, String variant) {
        if (notificationEngine == null || bookingRepository == null) {
            return;
        }
        Set<UUID> personIds = bookingRepository.findReservedPersonIdsBySessionId(session.getClassSessionId());
        if (personIds.isEmpty()) {
            return;
        }
        String courseName = session.getCourse() != null ? session.getCourse().getName() : "Khóa học";
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.CLASS_SESSION_STATUS_CHANGED,
                variant,
                session.getClassSessionId().toString(),
                "TR03:" + session.getClassSessionId() + ":" + variant,
                NotificationRecipients.persons(personIds),
                Map.of(
                        "courseName", courseName,
                        "sessionLabel", NotificationFormatters.formatSession(session)),
                Map.of(
                        "classSessionId", session.getClassSessionId(),
                        "courseId", session.getCourse().getCourseId(),
                        "status", session.getStatus().name()),
                null
        ));
    }

    private void publishSessionDetailsChanged(ClassSession session, String variant) {
        if (notificationEngine == null || bookingRepository == null) {
            return;
        }
        Set<UUID> personIds = bookingRepository.findReservedPersonIdsBySessionId(session.getClassSessionId());
        if (personIds.isEmpty()) {
            return;
        }
        String courseName = session.getCourse() != null ? session.getCourse().getName() : "Khóa học";
        String locationLabel = session.getScheduleSnapshot() != null && session.getScheduleSnapshot().getLocation() != null
                ? session.getScheduleSnapshot().getLocation().name()
                : "";
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.CLASS_SESSION_DETAILS_CHANGED,
                variant,
                session.getClassSessionId().toString(),
                "TR04:" + session.getClassSessionId() + ":" + variant + ":" + session.getStartTime() + ":" + locationLabel,
                NotificationRecipients.persons(personIds),
                Map.of(
                        "courseName", courseName,
                        "sessionLabel", NotificationFormatters.formatSession(session),
                        "locationLabel", locationLabel),
                Map.of(
                        "classSessionId", session.getClassSessionId(),
                        "courseId", session.getCourse().getCourseId()),
                null
        ));
    }

    @Transactional
    public ClassSessionDTO.Response reopenAttendance(UUID id,
                                                     ClassSessionDTO.ReopenAttendanceRequest request) {
        if (request.attendanceReopenedUntil() == null
                || !request.attendanceReopenedUntil().isAfter(LocalDateTime.now())) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY,
                    "attendanceReopenedUntil must be in the future");
        }
        AccessContext context = currentAccessContextResolver.current();
        ClassSession entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        accessPolicy.requireCanManage(context, entity.getCourse().getCourseId(), entity.getSessionDate());
        entity.setAttendanceReopenedUntil(request.attendanceReopenedUntil());
        ClassSession saved = repository.save(entity);
        bumpSessionDomain();
        return mapper.toResponse(saved);
    }

    private ClassSession findAccessible(
            UUID id,
            AccessContext context,
            TrainingAccessScope scope
    ) {
        return repository.findAccessibleById(
                id,
                context.activePersonId(),
                scope.unrestricted()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
    }

    private void requireMutable(ClassSession entity) {
        if (entity.getStatus() != SessionStatus.SCHEDULED
                && entity.getStatus() != SessionStatus.POSTPONED) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE);
        }
        LocalDate today = LocalDate.now();
        if (entity.getSessionDate().isBefore(today)) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE);
        }
        if (entity.getSessionDate().equals(today)
                && (entity.getEndTime() == null || !entity.getEndTime().isAfter(LocalTime.now()))) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE);
        }
    }

    private void validateTime(LocalTime startTime,
                              LocalTime endTime) {
        if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_TIME_INVALID);
        }
    }

    private void validateNoBranchTimeOverlap(
            Long branchId,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            UUID excludedSessionId
    ) {
        if (branchId != null && repository.existsOverlappingSessionAtBranch(
                branchId, sessionDate, startTime, endTime, excludedSessionId)) {
            throw new ApiException(
                    GeneralErrorCode.INVALID_REQUEST_BODY,
                    "Khung giờ này bị trùng hoặc đè lên buổi học khác tại cùng cơ sở");
        }
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "classSessionCalendar",
            key = "'tenant:' + T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId() + ':session:' + @cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).SESSION, T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC) + ':calendar:' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#fromDate, #toDate, #root.target.viewerScopeKey())",
            condition = "@cacheFeatureFlags.isEnabled('training') and #fromDate != null and #toDate != null",
            unless = "#result == null"
    )
    public List<ClassSessionDTO.CalendarResponse> getCalendar(LocalDate fromDate,
                                                              LocalDate toDate) {
        validateCalendarRange(
                fromDate,
                toDate
        );
        AccessContext context = currentAccessContextResolver.current();
        log.info("Context.activePersonId: {}", context.activePersonId());
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        log.info("Scope.unrestricted: {}", scope.unrestricted());
        List<ClassSession> sessions = repository.findCalendarSessions(
                fromDate,
                toDate,
                context.activePersonId(),
                scope.unrestricted()
        );
        Map<SessionPrimaryCoachKey, Person> primaryCoachBySessionKey =
                getPrimaryCoachesForRange(
                        sessions,
                        fromDate,
                        toDate
                );
        Map<UUID, List<CourseStaffAssignment>> staffAssignmentsByCourse =
                preloadStaffAssignmentsForCalendar(context, sessions, fromDate, toDate);
        Map<UUID, List<StudentEnrollment>> enrollmentsByCourse =
                preloadEnrollmentsForCalendar(context, sessions, fromDate, toDate);
        return sessions.stream()
                .sorted(Comparator.comparing(ClassSession::getSessionDate)
                                .thenComparing(ClassSession::getStartTime))
                .map(session -> {
                    ClassSessionDTO.CalendarResponse item = mapper.toCalendarResponse(
                            session,
                            primaryCoachBySessionKey.get(SessionPrimaryCoachKey.of(session))
                    );
                    if (item == null) {
                        return null;
                    }
                    return item.withCapabilities(evaluateCalendarCapabilities(
                            context, session, staffAssignmentsByCourse, enrollmentsByCourse));
                })
                .toList();
    }

    private ClassSessionDTO.Capabilities evaluateCapabilities(
            AccessContext context,
            ClassSession session,
            boolean hasDependentData
    ) {
        UUID courseId = session.getCourse() != null ? session.getCourse().getCourseId() : null;
        boolean canManage = accessPolicy.canManage(context, courseId, session.getSessionDate());
        boolean canTakeAttendance = canTakeAttendance(context, session, canManage);
        boolean mutable = isMutable(session);
        boolean canEdit = canManage
                && context.hasPermission(PermissionDefinition.CLASS_SESSION_UPDATE.getCode())
                && mutable;
        boolean canCancel = canEdit;
        boolean canDelete = canManage
                && context.hasPermission(PermissionDefinition.CLASS_SESSION_DELETE.getCode())
                && !hasDependentData;
        boolean canReopenAttendance = canManage
                && context.hasPermission(PermissionDefinition.CLASS_SESSION_UPDATE.getCode())
                && session.isAttendanceClosed();
        boolean canRequestLeave = canRequestLeaveForDetail(context, session);
        return new ClassSessionDTO.Capabilities(
                canTakeAttendance,
                canEdit,
                canCancel,
                canDelete,
                canReopenAttendance,
                canRequestLeave
        );
    }

    private ClassSessionDTO.CalendarCapabilities evaluateCalendarCapabilities(
            AccessContext context,
            ClassSession session,
            Map<UUID, List<CourseStaffAssignment>> staffAssignmentsByCourse,
            Map<UUID, List<StudentEnrollment>> enrollmentsByCourse
    ) {
        UUID courseId = session.getCourse() != null ? session.getCourse().getCourseId() : null;
        boolean canManage = context.hasUnrestrictedRole()
                || hasSingleEffectiveAssignment(staffAssignmentsByCourse, courseId, session.getSessionDate());
        boolean canTakeAttendance = canTakeAttendance(context, session, canManage);
        boolean canRequestLeave = canRequestLeaveInMemory(context, session, enrollmentsByCourse);
        boolean canNotify = canNotifyForSession(context, canManage);
        return new ClassSessionDTO.CalendarCapabilities(
                canTakeAttendance,
                canRequestLeave,
                canNotify
        );
    }

    private boolean canTakeAttendance(AccessContext context, ClassSession session, boolean canManage) {
        if (!canManage) {
            return false;
        }
        boolean hasAttendancePerm = context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_CREATE.getCode())
                || context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_UPDATE.getCode());
        if (!hasAttendancePerm) {
            return false;
        }
        boolean canBackfillClosed = context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_DELETE.getCode());
        SessionStatus status = session.getStatus();
        boolean statusAllows = status == SessionStatus.SCHEDULED
                || status == SessionStatus.ACTIVE
                || (canBackfillClosed && status == SessionStatus.COMPLETED);
        if (!statusAllows) {
            return false;
        }
        LocalDateTime reopenedUntil = session.getAttendanceReopenedUntil();
        return canBackfillClosed
                || !session.isAttendanceClosed()
                || (reopenedUntil != null && reopenedUntil.isAfter(LocalDateTime.now()));
    }

    private boolean isMutable(ClassSession entity) {
        if (entity.getStatus() != SessionStatus.SCHEDULED
                && entity.getStatus() != SessionStatus.POSTPONED) {
            return false;
        }
        LocalDate today = LocalDate.now();
        if (entity.getSessionDate().isBefore(today)) {
            return false;
        }
        return !entity.getSessionDate().equals(today)
                || (entity.getEndTime() != null && entity.getEndTime().isAfter(LocalTime.now()));
    }

    private boolean canRequestLeaveForDetail(AccessContext context, ClassSession session) {
        if (!context.hasPermission(PermissionDefinition.LEAVE_REQUEST_CREATE.getCode())
                || session.getStatus() != SessionStatus.SCHEDULED
                || session.getSessionDate() == null
                || !LocalDate.now().isBefore(session.getSessionDate())) {
            return false;
        }
        if (context.hasUnrestrictedRole()) {
            return true;
        }
        if (context.activePersonId() == null || studentEnrollmentRepository == null || session.getCourse() == null) {
            return false;
        }
        return !studentEnrollmentRepository.findActiveEnrollmentsForPersonCoursesBetween(
                context.activePersonId(),
                List.of(session.getCourse().getCourseId()),
                session.getSessionDate(),
                session.getSessionDate()
        ).isEmpty();
    }

    private boolean canRequestLeaveInMemory(
            AccessContext context,
            ClassSession session,
            Map<UUID, List<StudentEnrollment>> enrollmentsByCourse
    ) {
        if (!context.hasPermission(PermissionDefinition.LEAVE_REQUEST_CREATE.getCode())
                || session.getStatus() != SessionStatus.SCHEDULED
                || session.getSessionDate() == null
                || !LocalDate.now().isBefore(session.getSessionDate())) {
            return false;
        }
        if (context.hasUnrestrictedRole()) {
            return true;
        }
        if (context.activePersonId() == null || session.getCourse() == null) {
            return false;
        }
        List<StudentEnrollment> enrollments = enrollmentsByCourse.getOrDefault(session.getCourse().getCourseId(), List.of());
        LocalDate date = session.getSessionDate();
        return enrollments.stream().anyMatch(e ->
                !e.getStartDate().isAfter(date) && !e.getEndDate().isBefore(date));
    }

    private boolean canNotifyForSession(AccessContext context, boolean canManage) {
        if (context.hasUnrestrictedRole()
                || context.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode())
                || context.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode())) {
            return true;
        }
        boolean hasAssignedAnnouncementPerm =
                context.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED.getCode())
                        || context.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED.getCode());
        return hasAssignedAnnouncementPerm && canManage;
    }

    private Map<UUID, List<CourseStaffAssignment>> preloadStaffAssignmentsForCalendar(
            AccessContext context,
            List<ClassSession> sessions,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        if (sessions.isEmpty() || context.hasUnrestrictedRole() || context.activePersonId() == null) {
            return Map.of();
        }
        boolean needsAssignmentCheck =
                context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_CREATE.getCode())
                        || context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_UPDATE.getCode())
                        || context.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED.getCode())
                        || context.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED.getCode());
        if (!needsAssignmentCheck) {
            return Map.of();
        }
        Set<UUID> courseIds = sessions.stream()
                .map(s -> s.getCourse() != null ? s.getCourse().getCourseId() : null)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        return courseStaffAssignmentRepository.findEffectiveAssignmentsForStaffCoursesBetween(
                        context.activePersonId(), courseIds, fromDate, toDate)
                .stream()
                .collect(Collectors.groupingBy(a -> a.getCourseSchedule().getCourse().getCourseId()));
    }

    private Map<UUID, List<StudentEnrollment>> preloadEnrollmentsForCalendar(
            AccessContext context,
            List<ClassSession> sessions,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        if (sessions.isEmpty()
                || context.hasUnrestrictedRole()
                || context.activePersonId() == null
                || studentEnrollmentRepository == null
                || !context.hasPermission(PermissionDefinition.LEAVE_REQUEST_CREATE.getCode())) {
            return Map.of();
        }
        Set<UUID> courseIds = sessions.stream()
                .map(s -> s.getCourse() != null ? s.getCourse().getCourseId() : null)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        return studentEnrollmentRepository.findActiveEnrollmentsForPersonCoursesBetween(
                        context.activePersonId(), courseIds, fromDate, toDate)
                .stream()
                .flatMap(e -> e.getSchedules().stream()
                        .map(link -> Map.entry(link.getCourseSchedule().getCourse().getCourseId(), e)))
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())
                ));
    }

    private boolean hasSingleEffectiveAssignment(
            Map<UUID, List<CourseStaffAssignment>> assignmentsByCourse,
            UUID courseId,
            LocalDate sessionDate
    ) {
        if (courseId == null || sessionDate == null) {
            return false;
        }
        List<CourseStaffAssignment> matching = assignmentsByCourse.getOrDefault(courseId, List.of()).stream()
                .filter(a -> !a.getStartDate().isAfter(sessionDate)
                        && (a.getEndDate() == null || !a.getEndDate().isBefore(sessionDate)))
                .toList();
        return matching.size() == 1 && matching.getFirst().getAssignmentStatus().allowsPolicyAccess();
    }

    private ClassSessionDTO.LearningProgress toLearningProgress(
            ClassSessionRepository.LearningProgressRow row
    ) {
        return new ClassSessionDTO.LearningProgress(
                row.getScheduled(),
                row.getActive(),
                row.getCompleted(),
                row.getTerminated(),
                row.getCancelled(),
                row.getPostponed(),
                row.getTotal()
        );
    }

    private ClassSessionDTO.EvaluationStudent toEvaluationStudent(
            SessionAttendanceRepository.ClassSessionEvaluationRow row
    ) {
        var studentPerson = new com.dat.ai_receptionist_web.dto.Core.PersonDTO.SimpleResponse(
                row.getStudentPersonId(),
                row.getStudentFullName(),
                row.getStudentGender(),
                row.getStudentBirthDate(),
                row.getStudentPersonCode(),
                row.getStudentCurrentBelt(),
                row.getStudentStatus(),
                row.getStudentFaceImagePath(),
                null
        );
        ClassSessionDTO.EvaluationStudentEnrollment enrollment =
                new ClassSessionDTO.EvaluationStudentEnrollment(
                        row.getStudentEnrollmentId(),
                        studentPerson,
                        row.getCoursePurchaseId(),
                        row.getEnrollmentStartDate(),
                        row.getEnrollmentEndDate(),
                        row.getEnrollmentStatus()
                );
        ClassSessionDTO.EvaluationAttendance attendance = row.getSessionAttendanceId() == null
                ? null
                : new ClassSessionDTO.EvaluationAttendance(
                row.getSessionAttendanceId(),
                row.getCheckInTime(),
                row.getAttendanceStatus(),
                row.getEvaluationStatus(),
                row.getAttendanceNote()
        );
        return new ClassSessionDTO.EvaluationStudent(
                enrollment,
                studentPerson,
                attendance,
                row.getSessionAttendanceId() != null
        );
    }

    private ClassSessionDTO.EvaluationStudent toMakeupEvaluationStudent(
            SessionAttendanceRepository.MakeupClassSessionEvaluationRow row
    ) {
        var studentPerson = new com.dat.ai_receptionist_web.dto.Core.PersonDTO.SimpleResponse(
                row.getStudentPersonId(),
                row.getStudentFullName(),
                row.getStudentGender(),
                row.getStudentBirthDate(),
                row.getStudentPersonCode(),
                row.getStudentCurrentBelt(),
                row.getStudentStatus(),
                row.getStudentFaceImagePath(),
                null
        );
        return new ClassSessionDTO.EvaluationStudent(
                null,
                studentPerson,
                new ClassSessionDTO.EvaluationAttendance(
                        row.getSessionAttendanceId(),
                        row.getCheckInTime(),
                        row.getAttendanceStatus(),
                        row.getEvaluationStatus(),
                        row.getAttendanceNote()
                ),
                true
        );
    }

    private void validateCalendarRange(LocalDate fromDate,
                                       LocalDate toDate) {
        if (fromDate == null || toDate == null) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER,
                    "fromDate and toDate are required");
        }
        if (fromDate.isAfter(toDate)) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER,
                    "fromDate must be before or equal to toDate");
        }
    }

    private Map<SessionPrimaryCoachKey, Person> getPrimaryCoaches(List<ClassSession> sessions) {
        if (sessions.isEmpty()) {
            return Map.of();
        }
        LocalDate fromDate = sessions.stream()
                .map(ClassSession::getSessionDate)
                .min(LocalDate::compareTo)
                .orElseThrow();
        LocalDate toDate = sessions.stream()
                .map(ClassSession::getSessionDate)
                .max(LocalDate::compareTo)
                .orElseThrow();
        return getPrimaryCoachesForRange(sessions, fromDate, toDate);
    }

    private Map<SessionPrimaryCoachKey, Person> getPrimaryCoachesForRange(Collection<ClassSession> sessions,
                                                                          LocalDate fromDate,
                                                                          LocalDate toDate) {
        if (sessions.isEmpty()) {
            return Map.of();
        }
        Set<UUID> courseIds = sessions.stream()
                .map(session -> session.getCourse().getCourseId())
                .collect(Collectors.toSet());
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        List<CourseStaffAssignment> assignments =
                courseStaffAssignmentRepository.findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(
                        courseIds, fromDate, toDate);
        Map<UUID, List<CourseStaffAssignment>> assignmentsByCourseId = assignments.stream()
                .collect(Collectors.groupingBy(
                        assignment -> assignment.getCourseSchedule().getCourse().getCourseId(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        Map<SessionPrimaryCoachKey, Person> primaryCoachBySessionKey = new LinkedHashMap<>();
        for (ClassSession session : sessions) {
            Person primaryCoach = assignmentsByCourseId
                    .getOrDefault(session.getCourse().getCourseId(), List.of()).stream()
                    .filter(assignment -> isEffectiveOn(assignment, session.getSessionDate()))
                    .map(CourseStaffAssignment::getStaffPerson)
                    .findFirst()
                    .orElse(null);
            primaryCoachBySessionKey.put(SessionPrimaryCoachKey.of(session), primaryCoach);
        }
        return primaryCoachBySessionKey;
    }

    private boolean isEffectiveOn(CourseStaffAssignment assignment,
                                  LocalDate sessionDate) {
        return !assignment.getStartDate().isAfter(sessionDate)
                && (assignment.getEndDate() == null || !assignment.getEndDate().isBefore(sessionDate));
    }

    @Transactional(readOnly = true)
    public ClassSessionDTO.SessionCreationContextResponse getSessionCreationContext(
            UUID courseId,
            LocalDate sessionDate
    ) {
        LocalDate effectiveDate = sessionDate != null ? sessionDate : LocalDate.now();
        AccessContext context = currentAccessContextResolver.current();
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
        accessPolicy.requireCanManage(context, courseId, effectiveDate);

        List<ClassSessionDTO.SessionScheduleOption> scheduleOptions =
                courseScheduleRepository != null
                        ? courseScheduleRepository.findDetailedByCourseId(courseId).stream()
                                .filter(cs -> cs.getStatus() == com.dat.ai_receptionist_web.enums.Core.ScheduleStatus.ACTIVE)
                                .map(cs -> new ClassSessionDTO.SessionScheduleOption(
                                        cs.getCourseScheduleId(),
                                        cs.getWeekday().getCode(),
                                        cs.getStartTime(),
                                        cs.getEndTime(),
                                        cs.getBranch().getName()))
                                .toList()
                        : List.of();

        List<CourseStaffAssignment> staff = courseStaffAssignmentRepository
                .findEffectiveStaffByCourseIdsAndDate(
                        List.of(courseId),
                        java.util.EnumSet.allOf(com.dat.ai_receptionist_web.enums.Training.AssignmentType.class),
                        effectiveDate);
        Map<UUID, ClassSessionDTO.SessionCoachOption> uniqueCoaches = new LinkedHashMap<>();
        for (CourseStaffAssignment item : staff) {
            Person p = item.getStaffPerson();
            if (p != null && !uniqueCoaches.containsKey(p.getPersonId())) {
                uniqueCoaches.put(p.getPersonId(), new ClassSessionDTO.SessionCoachOption(
                        p.getPersonId(),
                        p.getFullName(),
                        p.getPersonCode(),
                        item.getAssignmentType() != null ? item.getAssignmentType().name() : null
                ));
            }
        }
        List<ClassSessionDTO.SessionCoachOption> coaches = new ArrayList<>(uniqueCoaches.values());

        List<StudentEnrollment> enrollments = studentEnrollmentRepository != null
                ? studentEnrollmentRepository.findActiveEnrollmentsForCourseOnDate(courseId, effectiveDate)
                : List.of();
        List<ClassSessionDTO.SessionStudentOption> studentOptions = enrollments.stream()
                .filter(e -> e.getStudentPerson() != null)
                .map(e -> new ClassSessionDTO.SessionStudentOption(
                        e.getStudentEnrollmentId(),
                        e.getStudentPerson().getPersonId(),
                        e.getStudentPerson().getFullName(),
                        e.getStudentPerson().getPersonCode(),
                        personFaceImageUrlResolver != null
                                ? personFaceImageUrlResolver.resolve(
                                        e.getStudentPerson().getPersonId(),
                                        e.getStudentPerson().getFaceImagePath())
                                : e.getStudentPerson().getFaceImagePath(),
                        e.getStatus() != null ? e.getStatus().name() : null
                ))
                .toList();

        return new ClassSessionDTO.SessionCreationContextResponse(
                course.getCourseId(),
                course.getName(),
                scheduleOptions,
                coaches,
                studentOptions,
                new ClassSessionDTO.SessionCreationSummary(coaches.size(), studentOptions.size()),
                new ClassSessionDTO.SessionCreationPermissions(true, true, false)
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<ClassSessionDTO.SessionCoachOption> getEligibleCoaches(
            UUID courseId,
            String search,
            Pageable pageable
    ) {
        AccessContext context = currentAccessContextResolver.current();
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND));
        accessPolicy.requireCanManage(context, courseId, LocalDate.now());
        if (personRepository == null || course.getTenantId() == null) {
            return PageResponse.of(Page.empty(pageable), p -> null);
        }
        String keyword = search == null ? "" : search.trim();
        Page<Person> page = personRepository.findEligibleCoaches(
                course.getTenantId(), keyword, pageable);
        return PageResponse.of(page, p -> new ClassSessionDTO.SessionCoachOption(
                p.getPersonId(), p.getFullName(), p.getPersonCode(), null));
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

    private void bumpSessionDomain() {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.SESSION);
    }

    private record SessionPrimaryCoachKey(UUID courseId, LocalDate sessionDate, UUID classSessionId) {
        private static SessionPrimaryCoachKey of(ClassSession session) {
            return new SessionPrimaryCoachKey(
                    session.getCourse().getCourseId(),
                    session.getSessionDate(),
                    session.getClassSessionId());
        }
    }
}
