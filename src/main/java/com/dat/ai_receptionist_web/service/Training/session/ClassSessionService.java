package com.dat.ai_receptionist_web.service.Training.session;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.ClassSessionScheduleSnapshot;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseScheduleResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final CourseScheduleResolver courseScheduleResolver;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository bookingRepository;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository leaveRequestRepository;
    private final SessionAttendanceRepository sessionAttendanceRepository;

    @Transactional(readOnly = true)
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
        return mapper.toResponse(session, toLearningProgress(progress));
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
        validateTime(request.startTime(), request.endTime());
        if (request.sessionDate().isBefore(LocalDate.now())) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE,
                    "Cannot create a class session in the past");
        }
        if (repository.existsByCourse_CourseIdAndSessionDateAndStatusNot(
                request.courseId(), request.sessionDate(), SessionStatus.CANCELLED)) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_ALREADY_EXISTS);
        }
        ClassSession entity = ClassSession.builder()
                .course(course)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.from(
                        course,
                        courseScheduleResolver.resolve(course, request.sessionDate())))
                .sessionDate(request.sessionDate())
                .status(request.status())
                .attendanceClosed(false)
                .attendanceReopenedUntil(null)
                .startTime(request.startTime())
                .endTime(request.endTime())
                .note(request.note())
                .build();
        return mapper.toResponse(repository.save(entity));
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
        if (!request.sessionDate().equals(entity.getSessionDate())
                && repository.existsByCourse_CourseIdAndSessionDateAndStatusNot(
                request.courseId(), request.sessionDate(), SessionStatus.CANCELLED)) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_ALREADY_EXISTS);
        }
        LocalTime oldStart = entity.getStartTime();
        LocalTime oldEnd = entity.getEndTime();
        String oldLocation = entity.getScheduleSnapshot() != null && entity.getScheduleSnapshot().getLocation() != null
                ? entity.getScheduleSnapshot().getLocation().name() : null;
        mapper.updateEntity(request, entity);
        entity.setScheduleSnapshot(ClassSessionScheduleSnapshot.from(
                entity.getCourse(),
                courseScheduleResolver.resolve(entity.getCourse(), request.sessionDate())));
        ClassSession saved = repository.save(entity);
        String newLocation = saved.getScheduleSnapshot() != null && saved.getScheduleSnapshot().getLocation() != null
                ? saved.getScheduleSnapshot().getLocation().name() : null;
        boolean timeChanged = !java.util.Objects.equals(oldStart, saved.getStartTime())
                || !java.util.Objects.equals(oldEnd, saved.getEndTime());
        boolean locationChanged = !java.util.Objects.equals(oldLocation, newLocation);
        if (timeChanged || locationChanged) {
            String variant = (timeChanged && locationChanged) ? "TIME_AND_LOCATION_CHANGED"
                    : (timeChanged ? "TIME_CHANGED" : "LOCATION_CHANGED");
            publishSessionDetailsChanged(saved, variant);
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession entity = findAccessible(id, context, accessPolicy.resolveWriteScope(context));
        accessPolicy.requireCanManage(context, entity.getCourse().getCourseId(), entity.getSessionDate());
        requireMutable(entity);
        entity.setStatus(SessionStatus.CANCELLED);
        publishSessionStatusChanged(entity, "CANCELLED");
        publishMakeupSessionAffected(entity);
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
        return mapper.toResponse(repository.save(entity));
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

    @Transactional(readOnly = true)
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
        return sessions.stream()
                .sorted(Comparator.comparing(ClassSession::getSessionDate)
                                .thenComparing(ClassSession::getStartTime))
                .map(session -> mapper.toCalendarResponse(
                        session,
                        primaryCoachBySessionKey.get(SessionPrimaryCoachKey.of(session))
                ))
                .toList();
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

    private record SessionPrimaryCoachKey(UUID courseId, LocalDate sessionDate, UUID classSessionId) {
        private static SessionPrimaryCoachKey of(ClassSession session) {
            return new SessionPrimaryCoachKey(
                    session.getCourse().getCourseId(),
                    session.getSessionDate(),
                    session.getClassSessionId());
        }
    }
}
