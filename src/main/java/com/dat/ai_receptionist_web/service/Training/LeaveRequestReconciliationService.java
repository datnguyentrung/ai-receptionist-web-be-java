package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.enums.Training.*;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Explicit, tenant-scoped repair. Never runs on startup or inside timetable GET.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LeaveRequestReconciliationService {
    private final LeaveRequestRepository requests;
    private final StudentSessionBookingRepository bookings;
    private final SessionAttendanceRepository attendance;
    private final LeaveRequestService leaveService;
    private final CurrentAccessContextResolver access;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    public record Result(
            UUID leaveRequestId,
            String status,
            List<String> issues,
            List<String> applied
    ) {
    }

    @Transactional(readOnly = true)
    public List<Result> scan(
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {
        requireAdmin();
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate) || page < 0 || size < 1 || size > 100)
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid reconciliation range/page"
            );
        return requests.findApprovedForReconciliation(
                fromDate,
                toDate,
                PageRequest.of(
                        page,
                        size
                )
        ).stream().map(id -> reconcile(
                id,
                true
        )).toList();
    }

    @Transactional
    public Result reconcile(
            UUID id,
            boolean dryRun) {
        requireAdmin();
        LeaveRequest request =
                (dryRun ? requests.findDetailedById(id) : requests.findByIdForUpdate(id))
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (request.getStatus() != LeaveRequestStatus.APPROVED) return result(
                id,
                "MANUAL_REVIEW",
                "NOT_APPROVED"
        );
        StudentEnrollment enrollment = request.getStudentEnrollment();
        if (enrollment == null || !enrollment.getStudentPerson().getPersonId().equals(request.getPerson().getPersonId()))
            return result(
                    id,
                    "MANUAL_REVIEW",
                    "MISSING_OR_MISMATCHED_ENROLLMENT"
            );
        if (!dryRun) leaveService.lockParticipation(request);
        ClassSession source = request.getClassSession();
        UUID personId = request.getPerson().getPersonId();
        if (attendance.existsByClassSession_ClassSessionIdAndPerson_PersonIdAndAttendanceStatusNot(
                source.getClassSessionId(),
                personId,
                AttendanceStatus.EXCUSED
        )) return result(
                id,
                "MANUAL_REVIEW",
                "CONFLICTING_SOURCE_ATTENDANCE"
        );
        ClassSession target = request.getMakeupClassSession();
        if (target != null && (target.getStatus() == SessionStatus.CANCELLED
                || target.getStatus() == SessionStatus.TERMINATED || target.getStatus() == SessionStatus.POSTPONED))
            return result(
                    id,
                    "MANUAL_REVIEW",
                    "MAKEUP_SESSION_CHANGED"
            );
        if (target == null && !request.isAcceptForfeit()) return result(
                id,
                "MANUAL_REVIEW",
                "NO_MAKEUP_OR_FORFEIT_DECISION"
        );
        var sourceBooking = bookings.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                enrollment.getStudentEnrollmentId(),
                source.getClassSessionId()
        );
        BookingStatus expectedSource = target == null ? BookingStatus.SETTLED : BookingStatus.CANCELLED;
        if (sourceBooking.isPresent() && sourceBooking.get().getStatus() != BookingStatus.RESERVED && sourceBooking.get().getStatus() != expectedSource)
            return result(
                    id,
                    "MANUAL_REVIEW",
                    "CONFLICTING_SOURCE_BOOKING"
            );
        Optional<StudentSessionBooking> targetBooking = target == null ? Optional.empty() :
                bookings.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(
                        enrollment.getStudentEnrollmentId(),
                        target.getClassSessionId()
                );
        if (targetBooking.isPresent()) {
            var b = targetBooking.get();
            if (b.getSource() != BookingSource.MAKEUP || b.getLeaveRequest() == null || !id.equals(b.getLeaveRequest().getLeaveRequestId()))
                return result(
                        id,
                        "MANUAL_REVIEW",
                        "TARGET_BOOKING_OWNED_BY_OTHER_PARTICIPATION"
                );
            if (b.getStatus() == BookingStatus.CANCELLED) return result(
                    id,
                    "MANUAL_REVIEW",
                    "MAKEUP_BOOKING_CANCELLED"
            );
        } else if (target != null) {
            if (attendance.existsByClassSession_ClassSessionIdAndPerson_PersonId(
                    target.getClassSessionId(),
                    personId
            ))
                return result(
                        id,
                        "MANUAL_REVIEW",
                        "MAKEUP_ATTENDANCE_WITHOUT_BOOKING"
                );
            // Historical attendance cannot be inferred from an approved plan.
            if (!LocalDateTime.of(
                    target.getSessionDate(),
                    target.getStartTime()
            ).isAfter(LocalDateTime.now())) return result(
                    id,
                    "MANUAL_REVIEW",
                    "MISSING_PAST_MAKEUP_BOOKING"
            );
            try {
                leaveService.validateMakeupEligibility(
                        enrollment,
                        source,
                        target,
                        personId
                );
            } catch (com.dat.ai_receptionist_web.error.ApiException ex) {
                return result(
                        id,
                        "MANUAL_REVIEW",
                        "MAKEUP_NO_LONGER_ELIGIBLE"
                );
            }
        }
        List<String> issues = new ArrayList<>();
        if (sourceBooking.isEmpty() || sourceBooking.get().getStatus() != expectedSource) issues.add("SOURCE_BOOKING");
        if (target != null && targetBooking.isEmpty()) issues.add("MAKEUP_BOOKING");
        boolean missingExcused = !attendance.existsByClassSession_ClassSessionIdAndPerson_PersonId(
                source.getClassSessionId(),
                personId
        );
        if (missingExcused) issues.add("EXCUSED_ATTENDANCE");
        if (issues.isEmpty()) return new Result(
                id,
                "CONSISTENT",
                List.of(),
                List.of()
        );
        if (dryRun) return new Result(
                id,
                "REPAIRABLE",
                List.copyOf(issues),
                List.of()
        );
        LocalDateTime now = LocalDateTime.now();
        if (issues.contains("SOURCE_BOOKING")) {
            var b = sourceBooking.orElseGet(() -> StudentSessionBooking.builder().enrollment(enrollment).classSession(source).source(BookingSource.RECURRING).bookedAt(request.getReviewedAt() == null ? now : request.getReviewedAt()).build());
            b.setStatus(expectedSource);
            if (expectedSource == BookingStatus.CANCELLED) b.setCancelledAt(now);
            else b.setSettledAt(now);
            bookings.save(b);
        }
        if (issues.contains("MAKEUP_BOOKING"))
            bookings.save(StudentSessionBooking.builder().enrollment(enrollment).classSession(target).leaveRequest(request).source(BookingSource.MAKEUP).status(BookingStatus.RESERVED).bookedAt(now).build());
        if (missingExcused)
            attendance.save(SessionAttendance.builder().classSession(source).person(request.getPerson()).studentEnrollment(enrollment).attendanceStatus(AttendanceStatus.EXCUSED).build());
        if (cacheInvalidator != null) {
            UUID tenantId = request.getTenantId() != null
                    ? request.getTenantId()
                    : com.dat.ai_receptionist_web.context.TenantContext.getTenantIdOrNull();
            if (tenantId != null) {
                cacheInvalidator.bumpEpochAfterCommit(tenantId, CacheDomain.ENROLLMENT, CacheDomain.SESSION, CacheDomain.ATTENDANCE);
            } else {
                cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION, CacheDomain.ATTENDANCE);
            }
        }
        log.info(
                "Leave reconciliation applied request={} actor={} repairs={}",
                id,
                access.current().userId(),
                issues
        );
        return new Result(
                id,
                "REPAIRED",
                List.copyOf(issues),
                List.copyOf(issues)
        );
    }

    private Result result(
            UUID id,
            String status,
            String issue) {
        return new Result(
                id,
                status,
                List.of(issue),
                List.of()
        );
    }

    private void requireAdmin() {
        if (!access.current().hasUnrestrictedRole()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
