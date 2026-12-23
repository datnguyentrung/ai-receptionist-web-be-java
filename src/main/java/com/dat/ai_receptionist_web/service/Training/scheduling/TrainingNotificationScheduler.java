package com.dat.ai_receptionist_web.service.Training.scheduling;

import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.enums.Training.*;
import com.dat.ai_receptionist_web.repository.Training.*;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import com.dat.ai_receptionist_web.service.Training.EnrollmentQuotaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Scheduler thông báo cho toàn bộ nghiệp vụ Training & BeltExam.
 * Chạy theo từng Tenant ACTIVE qua TenantJobRunner, không hardcode dữ liệu giả.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TrainingNotificationScheduler {
    private final TenantJobRunner tenantJobRunner;
    private final NotificationScheduleCoordinator coordinator;
    private final ClassSessionRepository classSessionRepository;
    private final StudentSessionBookingRepository bookingRepository;
    private final SessionAttendanceRepository attendanceRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final CourseStaffAssignmentRepository assignmentRepository;
    private final CoachTimesheetRepository timesheetRepository;
    private final StudentEnrollmentRepository enrollmentRepository;
    private final EnrollmentScheduleChangeRequestRepository scheduleChangeRepository;
    private final BeltExamRepository beltExamRepository;
    private final EnrollmentQuotaService enrollmentQuotaService;

    @Scheduled(cron = "${app.background.training-reminders-cron:0 */5 * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runFiveMinuteReminders() {
        tenantJobRunner.runForAllActiveTenants("training-notification-5m", this::processFiveMinuteTenant);
    }

    @Scheduled(cron = "${app.background.training-daily-cron:0 0 8 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runDailyReminders() {
        tenantJobRunner.runForAllActiveTenants("training-notification-daily", this::processDailyTenant);
    }

    @Scheduled(cron = "${app.background.training-weekly-cron:0 0 20 * * SUN}", zone = "Asia/Ho_Chi_Minh")
    public void runWeeklySummaries() {
        tenantJobRunner.runForAllActiveTenants("training-notification-weekly", this::processWeeklyTenant);
    }

    private record SessionAssignment(UUID sessionId, UUID assignmentId) {}

    void processFiveMinuteTenant(UUID tenantId) {
        LocalDateTime now = coordinator.now();
        LocalDate today = now.toLocalDate();
        List<ClassSession> todaySessions = classSessionRepository.findSessionsBetweenDatesAndStatuses(
                tenantId, today, today, List.of(SessionStatus.SCHEDULED, SessionStatus.ACTIVE, SessionStatus.COMPLETED));

        int startBeforeMin = coordinator.getIntParam(tenantId, NotificationEventCode.CLASS_SESSION_STARTING_SOON, "beforeMinutes", 60);
        int endBeforeMin = coordinator.getIntParam(tenantId, NotificationEventCode.CLASS_SESSION_ENDING_SOON, "beforeMinutes", 15);
        int studentOverdueMin = coordinator.getIntParam(tenantId, NotificationEventCode.STUDENT_CHECK_IN_OVERDUE, "overdueMinutes", 10);
        int coachBeforeMin = coordinator.getIntParam(tenantId, NotificationEventCode.COACH_SESSION_STARTING_SOON, "beforeMinutes", 30);
        int coachCheckInMin = coordinator.getIntParam(tenantId, NotificationEventCode.COACH_CHECK_IN_REQUIRED, "beforeMinutes", 5);
        int coachCheckOutAfterMin = coordinator.getIntParam(tenantId, NotificationEventCode.COACH_CHECK_OUT_REQUIRED, "afterMinutes", 15);
        int attIncompleteAfterMin = coordinator.getIntParam(tenantId, NotificationEventCode.SESSION_ATTENDANCE_INCOMPLETE, "afterMinutes", 30);
        int evalIncompleteAfterMin = coordinator.getIntParam(tenantId, NotificationEventCode.SESSION_EVALUATION_INCOMPLETE, "afterMinutes", 30);
        int leaveOverdueBeforeMin = coordinator.getIntParam(tenantId, NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE, "beforeMinutes", 60);

        List<ClassSession> candidates = todaySessions.stream()
                .filter(session -> session.getStartTime() != null && session.getEndTime() != null).toList();
        if (candidates.isEmpty()) return;
        List<UUID> sessionIds = candidates.stream().map(ClassSession::getClassSessionId).toList();
        Map<UUID, List<LeaveRequest>> leavesBySession = leaveRequestRepository.findByClassSessionIds(sessionIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(leave -> leave.getClassSession().getClassSessionId()));
        Set<UUID> scheduleIds = new LinkedHashSet<>();
        List<UUID> staffedSessionIds = new ArrayList<>();
        for (ClassSession candidate : candidates) {
            if (candidate.getCourseSchedule() != null) {
                scheduleIds.add(candidate.getCourseSchedule().getCourseScheduleId());
                staffedSessionIds.add(candidate.getClassSessionId());
            }
        }
        Map<UUID, List<CourseStaffAssignment>> assignmentsBySchedule = scheduleIds.isEmpty() ? Map.of()
                : assignmentRepository.findActiveForReminderSchedules(scheduleIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(assignment -> assignment.getCourseSchedule().getCourseScheduleId()));
        Map<SessionAssignment, CoachTimesheet> timesheets = new HashMap<>();
        if (!assignmentsBySchedule.isEmpty()) {
            timesheetRepository.findByClassSession_ClassSessionIdIn(staffedSessionIds).forEach(timesheet -> timesheets.put(
                    new SessionAssignment(timesheet.getClassSession().getClassSessionId(),
                            timesheet.getCourseStaffAssignment().getCourseStaffAssignmentId()), timesheet));
        }

        for (ClassSession session : candidates) {
            List<LeaveRequest> leaves = leavesBySession.getOrDefault(session.getClassSessionId(), List.of());
            LocalDateTime startAt = LocalDateTime.of(session.getSessionDate(), session.getStartTime());
            LocalDateTime endAt = LocalDateTime.of(session.getSessionDate(), session.getEndTime());

            // TR01 & TR05: 60m before session start
            if (session.getStatus() == SessionStatus.SCHEDULED
                    && !now.isBefore(startAt.minusMinutes(startBeforeMin)) && now.isBefore(startAt)) {
                List<StudentSessionBooking> makeupBookings = bookingRepository.findReservedMakeupBookingsBySessionId(session.getClassSessionId());
                Set<UUID> makeupPersons = new HashSet<>();
                String locationLabel = session.getScheduleSnapshot() != null && session.getScheduleSnapshot().getLocation() != null
                        ? session.getScheduleSnapshot().getLocation().name() : "";
                for (StudentSessionBooking mb : makeupBookings) {
                    if (mb.getEnrollment() == null || mb.getEnrollment().getStudentPerson() == null) continue;
                    UUID personId = mb.getEnrollment().getStudentPerson().getPersonId();
                    makeupPersons.add(personId);
                    UUID occId = UUID.nameUUIDFromBytes(("TR05:" + session.getClassSessionId() + ":" + personId).getBytes());
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("personId", personId);
                    payload.put("classSessionId", session.getClassSessionId());
                    payload.put("studentSessionBookingId", mb.getStudentSessionBookingId());
                    if (mb.getLeaveRequest() != null) {
                        payload.put("leaveRequestId", mb.getLeaveRequest().getLeaveRequestId());
                    }
                    coordinator.fireOnce(NotificationEventCode.MAKEUP_SESSION_STARTING_SOON, occId, () ->
                            new GenericNotificationCommand(
                                    NotificationEventCode.MAKEUP_SESSION_STARTING_SOON,
                                    null,
                                    session.getClassSessionId().toString(),
                                    "TR05:" + session.getClassSessionId() + ":" + personId,
                                    NotificationRecipients.person(personId),
                                    Map.of(
                                            "studentName", mb.getEnrollment().getStudentPerson().getFullName(),
                                            "startTime", session.getStartTime().toString(),
                                            "sessionDate", NotificationFormatters.formatDate(session.getSessionDate()),
                                            "locationLabel", locationLabel),
                                    payload,
                                    null));
                }

                Set<UUID> reservedPersons = new LinkedHashSet<>(bookingRepository.findReservedPersonIdsBySessionId(session.getClassSessionId()));
                reservedPersons.removeAll(makeupPersons);
                if (!reservedPersons.isEmpty()) {
                    coordinator.fireOnce(NotificationEventCode.CLASS_SESSION_STARTING_SOON, session.getClassSessionId(), () ->
                            new GenericNotificationCommand(
                                    NotificationEventCode.CLASS_SESSION_STARTING_SOON,
                                    null,
                                    session.getClassSessionId().toString(),
                                    "TR01:" + session.getClassSessionId(),
                                    NotificationRecipients.persons(reservedPersons),
                                    Map.of(
                                            "courseName", session.getCourse().getName(),
                                            "sessionLabel", NotificationFormatters.formatSession(session),
                                            "minutesBefore", startBeforeMin),
                                    Map.of(
                                            "classSessionId", session.getClassSessionId(),
                                            "courseId", session.getCourse().getCourseId()),
                                    null));
                }
            }

            // TR02: 15m before session end (only checked-in students without approved EARLY_LEAVE)
            if ((session.getStatus() == SessionStatus.SCHEDULED || session.getStatus() == SessionStatus.ACTIVE)
                    && !now.isBefore(endAt.minusMinutes(endBeforeMin)) && now.isBefore(endAt.plusMinutes(15))) {
                List<SessionAttendance> presentList = attendanceRepository.findByClassSession_ClassSessionId(session.getClassSessionId())
                        .stream()
                        .filter(a -> a.getPerson() != null
                                && (a.getAttendanceStatus() == AttendanceStatus.PRESENT
                                || a.getAttendanceStatus() == AttendanceStatus.LATE
                                || a.getAttendanceStatus() == AttendanceStatus.MAKEUP))
                        .toList();
                Set<UUID> earlyLeavePersons = new HashSet<>();
                leaves.stream()
                        .filter(lr -> lr.getPurpose() == LeaveRequestPurpose.EARLY_LEAVE
                                && lr.getStatus() == LeaveRequestStatus.APPROVED
                                && lr.getPerson() != null)
                        .forEach(lr -> earlyLeavePersons.add(lr.getPerson().getPersonId()));
                Set<UUID> pickupPersons = new LinkedHashSet<>();
                for (SessionAttendance sa : presentList) {
                    if (!earlyLeavePersons.contains(sa.getPerson().getPersonId())) {
                        pickupPersons.add(sa.getPerson().getPersonId());
                    }
                }
                if (!pickupPersons.isEmpty()) {
                    coordinator.fireOnce(NotificationEventCode.CLASS_SESSION_ENDING_SOON, session.getClassSessionId(), () ->
                            new GenericNotificationCommand(
                                    NotificationEventCode.CLASS_SESSION_ENDING_SOON,
                                    null,
                                    session.getClassSessionId().toString(),
                                    "TR02:" + session.getClassSessionId(),
                                    NotificationRecipients.persons(pickupPersons),
                                    Map.of(
                                            "courseName", session.getCourse().getName(),
                                            "endTimeLabel", session.getEndTime().toString()),
                                    Map.of(
                                            "classSessionId", session.getClassSessionId(),
                                            "courseId", session.getCourse().getCourseId()),
                                    null));
                }
            }

            // AT02: 10m after start, student reserved but no attendance and no approved leave
            if (session.getStatus() != SessionStatus.CANCELLED && session.getStatus() != SessionStatus.POSTPONED
                    && !now.isBefore(startAt.plusMinutes(studentOverdueMin)) && now.isBefore(endAt)) {
                Set<UUID> attendedPersons = new HashSet<>();
                attendanceRepository.findByClassSession_ClassSessionId(session.getClassSessionId())
                        .forEach(a -> {
                            if (a.getPerson() != null) attendedPersons.add(a.getPerson().getPersonId());
                        });
                Set<UUID> approvedLeavePersons = new HashSet<>();
                leaves.stream()
                        .filter(lr -> lr.getStatus() == LeaveRequestStatus.APPROVED && lr.getPerson() != null)
                        .forEach(lr -> approvedLeavePersons.add(lr.getPerson().getPersonId()));
                Set<UUID> reservedPersons = bookingRepository.findReservedPersonIdsBySessionId(session.getClassSessionId());
                for (UUID personId : reservedPersons) {
                    if (!attendedPersons.contains(personId) && !approvedLeavePersons.contains(personId)) {
                        UUID occurrenceId = UUID.nameUUIDFromBytes(("AT02:" + session.getClassSessionId() + ":" + personId).getBytes());
                        coordinator.fireOnce(NotificationEventCode.STUDENT_CHECK_IN_OVERDUE, occurrenceId, () ->
                                new GenericNotificationCommand(
                                        NotificationEventCode.STUDENT_CHECK_IN_OVERDUE,
                                        null,
                                        session.getClassSessionId().toString(),
                                        "AT02:" + session.getClassSessionId() + ":" + personId,
                                        NotificationRecipients.person(personId),
                                        Map.of("studentName", "học viên", "overdueMinutes", studentOverdueMin),
                                        Map.of("personId", personId, "classSessionId", session.getClassSessionId()),
                                        null));
                    }
                }
            }

            // LR05: pending leave requests within 60m of session start, repeat 15m
            leaves.stream()
                    .filter(lr -> lr.getStatus() == LeaveRequestStatus.PENDING)
                    .forEach(lr -> {
                        if (!now.isBefore(startAt.minusMinutes(leaveOverdueBeforeMin)) && now.isBefore(endAt)) {
                            coordinator.fireRepeated(
                                    NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE,
                                    lr.getLeaveRequestId(),
                                    Duration.ofMinutes(15),
                                    () -> new GenericNotificationCommand(
                                            NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE,
                                            lr.getPurpose() != null ? lr.getPurpose().name() : "LEAVE",
                                            lr.getLeaveRequestId().toString(),
                                            null,
                                            NotificationRecipients.permissions("LEAVE_REQUEST_REVIEW"),
                                            Map.of(
                                                    "studentName", lr.getPerson() != null ? lr.getPerson().getFullName() : "Học viên",
                                                    "leaveLabel", NotificationFormatters.formatSession(session)),
                                            Map.of(
                                                    "leaveRequestId", lr.getLeaveRequestId(),
                                                    "personId", lr.getPerson() != null ? lr.getPerson().getPersonId() : "",
                                                    "classSessionId", session.getClassSessionId()),
                                            null));
                        }
                    });

            // ST04, ST05, ST06, ST07, ST08, ST09: Coach & session tasks
            if (session.getCourseSchedule() == null) continue;
            processSessionStaffNotifications(
                    session, assignmentsBySchedule.getOrDefault(session.getCourseSchedule().getCourseScheduleId(), List.of()),
                    timesheets, now, startAt, endAt,
                    coachBeforeMin, coachCheckInMin, coachCheckOutAfterMin,
                    attIncompleteAfterMin, evalIncompleteAfterMin);
        }
    }

    private void processSessionStaffNotifications(
            ClassSession session,
            List<CourseStaffAssignment> assignments,
            Map<SessionAssignment, CoachTimesheet> timesheets,
            LocalDateTime now,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int coachBeforeMin,
            int coachCheckInMin,
            int coachCheckOutAfterMin,
            int attIncompleteAfterMin,
            int evalIncompleteAfterMin) {
        List<CourseStaffAssignment> activeAssignments = assignments.stream()
                .filter(a -> !session.getSessionDate().isBefore(a.getStartDate())
                        && (a.getEndDate() == null || !session.getSessionDate().isAfter(a.getEndDate())))
                .toList();

        if (activeAssignments.isEmpty() && !now.isBefore(startAt) && now.isBefore(endAt)) {
            coordinator.fireRepeated(
                    NotificationEventCode.CLASS_SESSION_COACH_MISSING,
                    session.getClassSessionId(),
                    Duration.ofMinutes(15),
                    () -> new GenericNotificationCommand(
                            NotificationEventCode.CLASS_SESSION_COACH_MISSING,
                            "NO_ASSIGNMENT",
                            session.getClassSessionId().toString(),
                            null,
                            NotificationRecipients.permissions("COACH_TIMESHEET_UPDATE"),
                            Map.of(
                                    "courseName", session.getCourse().getName(),
                                    "startTime", startAt.toLocalTime().toString()),
                            Map.of(
                                    "classSessionId", session.getClassSessionId(),
                                    "courseId", session.getCourse().getCourseId()),
                            null));
            return;
        }

        for (CourseStaffAssignment assignment : activeAssignments) {
            if (assignment.getStaffPerson() == null) {
                continue;
            }
            UUID coachPersonId = assignment.getStaffPerson().getPersonId();
            CoachTimesheet timesheet = timesheets.get(
                    new SessionAssignment(session.getClassSessionId(), assignment.getCourseStaffAssignmentId()));

            if (!now.isBefore(startAt.minusMinutes(coachBeforeMin)) && now.isBefore(startAt)) {
                coordinator.fireOnce(NotificationEventCode.COACH_SESSION_STARTING_SOON, assignment.getCourseStaffAssignmentId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.COACH_SESSION_STARTING_SOON,
                                null,
                                session.getClassSessionId().toString(),
                                "ST04:" + session.getClassSessionId() + ":" + coachPersonId,
                                NotificationRecipients.person(coachPersonId),
                                Map.of(
                                        "courseName", session.getCourse().getName(),
                                        "sessionLabel", NotificationFormatters.formatSession(session),
                                        "minutesBefore", coachBeforeMin),
                                Map.of("classSessionId", session.getClassSessionId(), "personId", coachPersonId),
                                null));
            }

            boolean checkedIn = timesheet != null && timesheet.getCheckInTime() != null;
            if (!checkedIn && !now.isBefore(startAt.minusMinutes(coachCheckInMin)) && now.isBefore(endAt)) {
                coordinator.fireRepeated(
                        NotificationEventCode.COACH_CHECK_IN_REQUIRED,
                        assignment.getCourseStaffAssignmentId(),
                        Duration.ofMinutes(5),
                        () -> new GenericNotificationCommand(
                                NotificationEventCode.COACH_CHECK_IN_REQUIRED,
                                null,
                                session.getClassSessionId().toString(),
                                null,
                                NotificationRecipients.person(coachPersonId),
                                Map.of("courseName", session.getCourse().getName()),
                                Map.of("classSessionId", session.getClassSessionId(), "personId", coachPersonId),
                                null));
            } else if (checkedIn) {
                coordinator.stopReminder(NotificationEventCode.COACH_CHECK_IN_REQUIRED, assignment.getCourseStaffAssignmentId());
            }

            boolean checkedOut = timesheet != null && timesheet.getCheckOutTime() != null;
            if (checkedIn && !checkedOut && !now.isBefore(endAt.plusMinutes(coachCheckOutAfterMin))) {
                coordinator.fireRepeated(
                        NotificationEventCode.COACH_CHECK_OUT_REQUIRED,
                        assignment.getCourseStaffAssignmentId(),
                        Duration.ofMinutes(60),
                        () -> new GenericNotificationCommand(
                                NotificationEventCode.COACH_CHECK_OUT_REQUIRED,
                                null,
                                session.getClassSessionId().toString(),
                                null,
                                NotificationRecipients.person(coachPersonId),
                                Map.of("courseName", session.getCourse().getName()),
                                Map.of("classSessionId", session.getClassSessionId(), "personId", coachPersonId),
                                null));
            } else if (checkedOut) {
                coordinator.stopReminder(NotificationEventCode.COACH_CHECK_OUT_REQUIRED, assignment.getCourseStaffAssignmentId());
            }
        }

        // ST08 & ST09: Session attendance / evaluation incomplete after session end
        if (!now.isBefore(endAt.plusMinutes(attIncompleteAfterMin))) {
            Set<UUID> reserved = bookingRepository.findReservedPersonIdsBySessionId(session.getClassSessionId());
            List<SessionAttendance> attendances = attendanceRepository.findByClassSession_ClassSessionId(session.getClassSessionId());
            if (!reserved.isEmpty() && attendances.size() < reserved.size()) {
                for (CourseStaffAssignment assignment : activeAssignments) {
                    if (assignment.getStaffPerson() == null) continue;
                    UUID coachPersonId = assignment.getStaffPerson().getPersonId();
                    coordinator.fireRepeated(
                            NotificationEventCode.SESSION_ATTENDANCE_INCOMPLETE,
                            session.getClassSessionId(),
                            Duration.ofMinutes(60),
                            () -> new GenericNotificationCommand(
                                    NotificationEventCode.SESSION_ATTENDANCE_INCOMPLETE,
                                    null,
                                    session.getClassSessionId().toString(),
                                    null,
                                    NotificationRecipients.person(coachPersonId),
                                    Map.of(
                                            "courseName", session.getCourse().getName(),
                                            "sessionLabel", NotificationFormatters.formatSession(session)),
                                    Map.of("classSessionId", session.getClassSessionId(), "personId", coachPersonId),
                                    null));
                }
            } else {
                coordinator.stopReminder(NotificationEventCode.SESSION_ATTENDANCE_INCOMPLETE, session.getClassSessionId());
            }

            long pendingEvalCount = attendances.stream()
                    .filter(a -> a.getEvaluationStatus() == null || a.getEvaluationStatus() == EvaluationStatus.PENDING)
                    .count();
            if (!attendances.isEmpty() && pendingEvalCount > 0) {
                for (CourseStaffAssignment assignment : activeAssignments) {
                    if (assignment.getStaffPerson() == null) continue;
                    UUID coachPersonId = assignment.getStaffPerson().getPersonId();
                    coordinator.fireRepeated(
                            NotificationEventCode.SESSION_EVALUATION_INCOMPLETE,
                            session.getClassSessionId(),
                            Duration.ofMinutes(120),
                            () -> new GenericNotificationCommand(
                                    NotificationEventCode.SESSION_EVALUATION_INCOMPLETE,
                                    null,
                                    session.getClassSessionId().toString(),
                                    null,
                                    NotificationRecipients.person(coachPersonId),
                                    Map.of(
                                            "courseName", session.getCourse().getName(),
                                            "sessionDate", NotificationFormatters.formatDate(session.getSessionDate()),
                                            "pendingCount", String.valueOf(pendingEvalCount)),
                                    Map.of("classSessionId", session.getClassSessionId(), "personId", coachPersonId),
                                    null));
                }
            } else {
                coordinator.stopReminder(NotificationEventCode.SESSION_EVALUATION_INCOMPLETE, session.getClassSessionId());
            }
        }
    }

    void processDailyTenant(UUID tenantId) {
        LocalDate today = coordinator.now().toLocalDate();

        // BE02: 7d and 1d before BeltExam
        List<BeltExam> upcomingExams = beltExamRepository.findUpcomingPendingByExamDates(
                tenantId, List.of(today.plusDays(7), today.plusDays(1)), BeltExamResult.PENDING);
        for (BeltExam exam : upcomingExams) {
            if (exam.getPerson() == null) continue;
            long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, exam.getExamDate());
            String variant = exam.getType() == BeltExamType.MOCK ? "MOCK" : "PROMOTION";
            coordinator.fireOnce(
                    NotificationEventCode.BELT_EXAM_STARTING_SOON,
                    UUID.nameUUIDFromBytes(("BE02:" + exam.getBeltExamId() + ":" + daysLeft).getBytes()),
                    () -> new GenericNotificationCommand(
                            NotificationEventCode.BELT_EXAM_STARTING_SOON,
                            variant,
                            exam.getBeltExamId().toString(),
                            "BE02:" + exam.getBeltExamId() + ":" + daysLeft,
                            NotificationRecipients.person(exam.getPerson().getPersonId()),
                            Map.of(
                                    "studentName", exam.getPerson().getFullName(),
                                    "examDateLabel", NotificationFormatters.formatDate(exam.getExamDate())),
                            Map.of(
                                    "beltExamId", exam.getBeltExamId(),
                                    "personId", exam.getPerson().getPersonId(),
                                    "examType", exam.getType().name()),
                            null));
        }

        // EN01, EN03, EN04, EN05, EN06: Enrollment lifecycle reminders
        List<StudentEnrollment> activeEnrollments = enrollmentRepository.findByTenantIdAndStatus(tenantId, StudentEnrollmentStatus.ACTIVE);
        for (StudentEnrollment enrollment : activeEnrollments) {
            if (enrollment.getStudentPerson() == null) continue;
            UUID personId = enrollment.getStudentPerson().getPersonId();
            String planLabel = enrollment.getCoursePurchase() != null
                    && enrollment.getCoursePurchase().getTrainingPlan() != null
                    && enrollment.getCoursePurchase().getTrainingPlan().getCourse() != null
                    ? enrollment.getCoursePurchase().getTrainingPlan().getCourse().getName()
                    : "Gói tập";

            if (enrollment.getStartDate() != null && enrollment.getStartDate().equals(today.plusDays(1))) {
                coordinator.fireOnce(NotificationEventCode.ENROLLMENT_STARTING_SOON, enrollment.getStudentEnrollmentId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.ENROLLMENT_STARTING_SOON,
                                null,
                                enrollment.getStudentEnrollmentId().toString(),
                                "EN01:" + enrollment.getStudentEnrollmentId(),
                                NotificationRecipients.person(personId),
                                Map.of(
                                        "studentName", enrollment.getStudentPerson().getFullName(),
                                        "planLabel", planLabel,
                                        "startDateLabel", NotificationFormatters.formatDate(enrollment.getStartDate())),
                                Map.of(
                                        "studentEnrollmentId", enrollment.getStudentEnrollmentId(),
                                        "personId", personId),
                                null));
            }

            if (enrollment.getEndDate() != null) {
                long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, enrollment.getEndDate());
                int remainingSessions = (int) Math.max(0,
                        enrollmentQuotaService.totalGranted(enrollment) - enrollmentQuotaService.normalDebits(enrollment));
                boolean daysDue = (daysLeft == 7 || daysLeft == 1);
                boolean sessionsDue = (remainingSessions > 0 && remainingSessions <= 2);
                if (daysDue || sessionsDue) {
                    String variant = (daysDue && sessionsDue) ? "COMBINED" : (daysDue ? "DAYS" : "SESSIONS");
                    UUID occId = UUID.nameUUIDFromBytes(("EN03:" + enrollment.getStudentEnrollmentId() + ":" + variant + ":" + today).getBytes());
                    Map<String, Object> vars = new LinkedHashMap<>();
                    vars.put("studentName", enrollment.getStudentPerson().getFullName());
                    vars.put("planLabel", planLabel);
                    vars.put("remainingDays", Math.max(daysLeft, 0));
                    vars.put("remainingSessions", Math.max(remainingSessions, 0));
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("studentEnrollmentId", enrollment.getStudentEnrollmentId());
                    payload.put("personId", personId);
                    payload.put("remainingDays", Math.max(daysLeft, 0));
                    payload.put("remainingSessions", Math.max(remainingSessions, 0));
                    coordinator.fireOnce(NotificationEventCode.ENROLLMENT_RENEWAL_REMINDER, occId, () ->
                            new GenericNotificationCommand(
                                    NotificationEventCode.ENROLLMENT_RENEWAL_REMINDER,
                                    variant,
                                    enrollment.getStudentEnrollmentId().toString(),
                                    "EN03:" + enrollment.getStudentEnrollmentId() + ":" + variant + ":" + today,
                                    NotificationRecipients.person(personId),
                                    vars,
                                    payload,
                                    null));
                }
            }
        }

        // EN06: NEXT_ENROLLMENT_STARTING (1 day before PENDING_START)
        List<StudentEnrollment> pendingEnrollments = enrollmentRepository.findByTenantIdAndStatus(tenantId, StudentEnrollmentStatus.PENDING_START);
        Set<UUID> personsWithStartingNext = new HashSet<>();
        for (StudentEnrollment pending : pendingEnrollments) {
            if (pending.getStudentPerson() == null || pending.getStartDate() == null) continue;
            if (pending.getStartDate().equals(today.plusDays(1))) {
                UUID personId = pending.getStudentPerson().getPersonId();
                personsWithStartingNext.add(personId);
                coordinator.fireOnce(NotificationEventCode.NEXT_ENROLLMENT_STARTING, pending.getStudentEnrollmentId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.NEXT_ENROLLMENT_STARTING,
                                null,
                                pending.getStudentEnrollmentId().toString(),
                                "EN06:" + pending.getStudentEnrollmentId(),
                                NotificationRecipients.person(personId),
                                Map.of(
                                        "studentName", pending.getStudentPerson().getFullName(),
                                        "startDateLabel", NotificationFormatters.formatDate(pending.getStartDate())),
                                Map.of(
                                        "personId", personId,
                                        "studentEnrollmentId", pending.getStudentEnrollmentId()),
                                null));
            }
        }

        // EN04 (3d overdue, once) & EN05 (expired retention for staff)
        List<StudentEnrollment> expiredEnrollments = enrollmentRepository.findByTenantIdAndStatus(tenantId, StudentEnrollmentStatus.EXPIRED);
        for (StudentEnrollment expired : expiredEnrollments) {
            if (expired.getStudentPerson() == null || expired.getEndDate() == null) continue;
            UUID personId = expired.getStudentPerson().getPersonId();
            if (personsWithStartingNext.contains(personId)) continue;
            long overdueDays = java.time.temporal.ChronoUnit.DAYS.between(expired.getEndDate(), today);
            if (overdueDays == 3) {
                coordinator.fireOnce(NotificationEventCode.ENROLLMENT_RENEWAL_OVERDUE, expired.getStudentEnrollmentId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.ENROLLMENT_RENEWAL_OVERDUE,
                                null,
                                expired.getStudentEnrollmentId().toString(),
                                "EN04:" + expired.getStudentEnrollmentId(),
                                NotificationRecipients.person(personId),
                                Map.of(
                                        "studentName", expired.getStudentPerson().getFullName(),
                                        "overdueDays", overdueDays),
                                Map.of(
                                        "personId", personId,
                                        "studentEnrollmentId", expired.getStudentEnrollmentId()),
                                null));
                coordinator.fireOnce(NotificationEventCode.ENROLLMENT_RETENTION_REQUIRED, expired.getStudentEnrollmentId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.ENROLLMENT_RETENTION_REQUIRED,
                                null,
                                expired.getStudentEnrollmentId().toString(),
                                "EN05:" + expired.getStudentEnrollmentId(),
                                NotificationRecipients.permissions("STUDENT_ENROLLMENT_READ"),
                                Map.of("studentName", expired.getStudentPerson().getFullName()),
                                Map.of(
                                        "personId", personId,
                                        "studentEnrollmentId", expired.getStudentEnrollmentId()),
                                null));
            }
        }

        // ST03: Staff assignment starting tomorrow
        for (CourseStaffAssignment assignment : assignmentRepository.findByStartDateAndAssignmentStatus(
                tenantId, today.plusDays(1), CourseStaffAssignmentStatus.ACTIVE)) {
            if (assignment.getStaffPerson() == null || assignment.getCourseSchedule() == null || assignment.getCourseSchedule().getCourse() == null) {
                continue;
            }
            UUID staffPersonId = assignment.getStaffPerson().getPersonId();
            coordinator.fireOnce(NotificationEventCode.STAFF_ASSIGNMENT_STARTING_SOON, assignment.getCourseStaffAssignmentId(), () ->
                    new GenericNotificationCommand(
                            NotificationEventCode.STAFF_ASSIGNMENT_STARTING_SOON,
                            null,
                            assignment.getCourseStaffAssignmentId().toString(),
                            "ST03:" + assignment.getCourseStaffAssignmentId(),
                            NotificationRecipients.person(staffPersonId),
                            Map.of(
                                    "courseName", assignment.getCourseSchedule().getCourse().getName(),
                                    "startDateLabel", NotificationFormatters.formatDate(assignment.getStartDate())),
                            Map.of(
                                    "courseStaffAssignmentId", assignment.getCourseStaffAssignmentId(),
                                    "personId", staffPersonId,
                                    "courseScheduleId", assignment.getCourseSchedule().getCourseScheduleId()),
                            null));
        }

        // SC03: Approved schedule change effective tomorrow
        for (EnrollmentScheduleChangeRequest changeReq : scheduleChangeRepository.findByStatusAndEffectiveFrom(
                tenantId, EnrollmentScheduleChangeRequestStatus.APPROVED, today.plusDays(1))) {
            var enrollment = changeReq.getCurrentSchedule() != null ? changeReq.getCurrentSchedule().getStudentEnrollment() : null;
            if (enrollment == null || enrollment.getStudentPerson() == null) continue;
            UUID personId = enrollment.getStudentPerson().getPersonId();
            coordinator.fireOnce(NotificationEventCode.ENROLLMENT_SCHEDULE_CHANGE_EFFECTIVE_SOON, changeReq.getEnrollmentScheduleChangeRequestId(), () ->
                    new GenericNotificationCommand(
                            NotificationEventCode.ENROLLMENT_SCHEDULE_CHANGE_EFFECTIVE_SOON,
                            null,
                            changeReq.getEnrollmentScheduleChangeRequestId().toString(),
                            "SC03:" + changeReq.getEnrollmentScheduleChangeRequestId(),
                            NotificationRecipients.person(personId),
                            Map.of(
                                    "studentName", enrollment.getStudentPerson().getFullName(),
                                    "effectiveFromLabel", NotificationFormatters.formatDate(changeReq.getEffectiveFrom())),
                            Map.of(
                                    "enrollmentScheduleChangeRequestId", changeReq.getEnrollmentScheduleChangeRequestId(),
                                    "personId", personId,
                                    "studentEnrollmentId", enrollment.getStudentEnrollmentId()),
                            null));
        }
    }

    void processWeeklyTenant(UUID tenantId) {
        LocalDate today = coordinator.now().toLocalDate();
        LocalDate nextWeekStart = today.plusDays(1);
        LocalDate nextWeekEnd = today.plusDays(7);
        List<ClassSession> nextWeek = classSessionRepository.findSessionsBetweenDatesAndStatuses(
                tenantId, nextWeekStart, nextWeekEnd, List.of(SessionStatus.SCHEDULED));
        List<StudentSessionBookingRepository.ReservedSessionCount> schedule = nextWeek.isEmpty() ? List.of()
                : bookingRepository.countReservedSessionsByPerson(nextWeek.stream().map(ClassSession::getClassSessionId).toList());
        for (var entry : schedule) {
            UUID personId = entry.getPersonId();
            UUID occId = UUID.nameUUIDFromBytes(("TR06:" + personId + ":" + nextWeekStart).getBytes());
            coordinator.fireOnce(NotificationEventCode.WEEKLY_TRAINING_SCHEDULE, occId, () ->
                    new GenericNotificationCommand(
                            NotificationEventCode.WEEKLY_TRAINING_SCHEDULE,
                            null,
                            personId.toString(),
                            "TR06:" + personId + ":" + nextWeekStart,
                            NotificationRecipients.person(personId),
                            Map.of(
                                    "studentName", "học viên",
                                    "sessionCount", Math.toIntExact(entry.getSessionCount()),
                                    "periodStartLabel", NotificationFormatters.formatDate(nextWeekStart),
                                    "periodEndLabel", NotificationFormatters.formatDate(nextWeekEnd)),
                            Map.of(
                                    "personId", personId,
                                    "periodStart", nextWeekStart.toString(),
                                    "periodEnd", nextWeekEnd.toString()),
                            null));
        }

        // AT05: Weekly periodic training evaluation (past 7 days)
        LocalDate evalStart = today.minusDays(6);
        List<ClassSession> pastSessions = classSessionRepository.findSessionsBetweenDatesAndStatuses(
                tenantId, evalStart, today, List.of(SessionStatus.COMPLETED, SessionStatus.ACTIVE));
        List<SessionAttendanceRepository.EvaluatedSessionCount> evaluations = pastSessions.isEmpty() ? List.of()
                : attendanceRepository.countEvaluatedSessionsByPerson(pastSessions.stream().map(ClassSession::getClassSessionId).toList());
        for (var entry : evaluations) {
            UUID personId = entry.getPersonId();
            UUID occId = UUID.nameUUIDFromBytes(("AT05:" + personId + ":" + evalStart).getBytes());
            coordinator.fireOnce(NotificationEventCode.PERIODIC_TRAINING_EVALUATION, occId, () ->
                    new GenericNotificationCommand(
                            NotificationEventCode.PERIODIC_TRAINING_EVALUATION,
                            null,
                            personId.toString(),
                            "AT05:" + personId + ":" + evalStart,
                            NotificationRecipients.person(personId),
                            Map.of(
                                    "evaluatedSessionCount", Math.toIntExact(entry.getSessionCount()),
                                    "studentName", Objects.requireNonNullElse(entry.getFullName(), "học viên"),
                                    "periodStartLabel", NotificationFormatters.formatDate(evalStart),
                                    "periodEndLabel", NotificationFormatters.formatDate(today)),
                            Map.of(
                                    "personId", personId,
                                    "periodStart", evalStart.toString(),
                                    "periodEnd", today.toString()),
                            null));
        }
    }
}
