package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Training.StudentSessionBooking;
import com.dat.ai_receptionist_web.dto.Training.StudentSessionBookingDTO;
import com.dat.ai_receptionist_web.enums.Training.BookingSource;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StudentSessionBookingService {
    private final StudentEnrollmentRepository enrollmentRepository;
    private final ClassSessionRepository classSessionRepository;
    private final StudentSessionBookingRepository bookingRepository;
    private final EnrollmentQuotaService quotaService;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final StudentEnrollmentAccessPolicy accessPolicy;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public List<StudentSessionBookingDTO.Response> list(UUID enrollmentId) {
        requireReadableEnrollment(enrollmentId);
        return bookingRepository.findDetailedByEnrollmentId(enrollmentId).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public List<StudentSessionBookingDTO.SessionOption> options(UUID enrollmentId, LocalDate from, LocalDate to) {
        // Không có luồng tự chọn buổi lẻ: mọi lịch thường kỳ được chốt lúc đăng ký.
        return List.of();
    }

    @Transactional(readOnly = true)
    public List<StudentSessionBookingDTO.Response> leaveOptions(UUID enrollmentId) {
        requireReadableEnrollment(enrollmentId);
        LocalDateTime now = LocalDateTime.now();
        return bookingRepository.findDetailedByEnrollmentId(enrollmentId).stream()
                .filter(booking -> booking.getStatus() == BookingStatus.RESERVED)
                .filter(booking -> booking.getSource() != BookingSource.MAKEUP)
                .filter(booking -> now.isBefore(LocalDateTime.of(booking.getClassSession().getSessionDate(), booking.getClassSession().getStartTime())))
                .map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public List<StudentSessionBookingDTO.SessionOption> makeupOptions(UUID enrollmentId, UUID leaveBookingId) {
        requireReadableEnrollment(enrollmentId);
        var enrollment = enrollmentRepository.findDetailedByIdForUpdate(enrollmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
        var source = bookingRepository.findByStudentSessionBookingIdAndEnrollment_StudentEnrollmentId(leaveBookingId, enrollmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.BOOKING_NOT_FOUND));
        if (source.getStatus() != BookingStatus.RESERVED || source.getSource() == BookingSource.MAKEUP) {
            throw new ApiException(TrainingErrorCode.MAKEUP_SOURCE_BOOKING_INVALID);
        }
        var candidates = classSessionRepository.findFutureBookableCandidates(LocalDate.now(), enrollment.getEndDate());
        if (candidates.isEmpty()) return List.of();
        var existing = bookingRepository.findDetailedByEnrollmentId(enrollmentId);
        var counts = bookingRepository.countBySessionIds(candidates.stream().map(com.dat.ai_receptionist_web.domain.Training.ClassSession::getClassSessionId).toList())
                .stream().collect(java.util.stream.Collectors.toMap(StudentSessionBookingRepository.SessionBookingCount::getSessionId,
                        StudentSessionBookingRepository.SessionBookingCount::getBookingCount));
        return candidates.stream().map(session -> makeupOption(enrollment, source, session, existing,
                counts.getOrDefault(session.getClassSessionId(), 0L))).toList();
    }

    @Transactional
    public StudentSessionBookingDTO.Response bookFlexible(UUID enrollmentId, UUID sessionId) {
        throw new ApiException(TrainingErrorCode.SCHEDULE_CHANGE_REQUIRED);
    }

    @Transactional
    public void cancel(UUID enrollmentId, UUID bookingId) {
        requireManageableEnrollment(enrollmentId);
        StudentSessionBooking booking = bookingRepository
                .findByStudentSessionBookingIdAndEnrollment_StudentEnrollmentId(bookingId, enrollmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.BOOKING_NOT_FOUND));
        if (booking.getSource() == BookingSource.RECURRING) {
            throw new ApiException(TrainingErrorCode.SCHEDULE_CHANGE_REQUIRED);
        }
        if (booking.getStatus() != BookingStatus.RESERVED) {
            throw new ApiException(TrainingErrorCode.BOOKING_CANCELLATION_CLOSED);
        }
        LocalDateTime start = LocalDateTime.of(booking.getClassSession().getSessionDate(), booking.getClassSession().getStartTime());
        if (!LocalDateTime.now().isBefore(start)) {
            throw new ApiException(TrainingErrorCode.BOOKING_CANCELLATION_CLOSED);
        }
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(LocalDateTime.now());
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
        }
    }

    private void requireReadableEnrollment(UUID enrollmentId) {
        AccessContext context = currentAccessContextResolver.current();
        requireAccessibleEnrollment(enrollmentId, context, accessPolicy.resolveReadScope(context));
    }

    private void requireManageableEnrollment(UUID enrollmentId) {
        AccessContext context = currentAccessContextResolver.current();
        requireAccessibleEnrollment(enrollmentId, context, accessPolicy.resolveWriteScope(context));
    }

    private void requireAccessibleEnrollment(UUID enrollmentId, AccessContext context, TrainingAccessScope scope) {
        enrollmentRepository.findAccessibleById(
                enrollmentId,
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.dependents(),
                scope.assignedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
    }

    private void requireBookable(com.dat.ai_receptionist_web.domain.Training.StudentEnrollment enrollment,
                                 com.dat.ai_receptionist_web.domain.Training.ClassSession session) {
        if (enrollment.getStatus() != StudentEnrollmentStatus.ACTIVE
                || session.getSessionDate().isBefore(enrollment.getStartDate())) {
            throw new ApiException(TrainingErrorCode.ENROLLMENT_NOT_ACTIVE);
        }
        if (session.getSessionDate().isAfter(enrollment.getEndDate())) {
            throw new ApiException(TrainingErrorCode.ENROLLMENT_EXPIRED);
        }
        if (session.getStatus() == SessionStatus.CANCELLED || session.getStatus() == SessionStatus.COMPLETED
                || !LocalDateTime.now().isBefore(LocalDateTime.of(session.getSessionDate(), session.getStartTime()))) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_IMMUTABLE);
        }
    }

    private StudentSessionBookingDTO.Response response(StudentSessionBooking booking) {
        return new StudentSessionBookingDTO.Response(booking.getStudentSessionBookingId(),
                booking.getEnrollment().getStudentEnrollmentId(), booking.getClassSession().getClassSessionId(),
                booking.getSource(), booking.getStatus(), booking.getBookedAt(), booking.getCancelledAt(), booking.getSettledAt());
    }

    private StudentSessionBookingDTO.SessionOption makeupOption(
            com.dat.ai_receptionist_web.domain.Training.StudentEnrollment enrollment,
            StudentSessionBooking source,
            com.dat.ai_receptionist_web.domain.Training.ClassSession session,
            List<StudentSessionBooking> existing, long booked) {
        String reason = null;
        LocalDateTime leaveStart = LocalDateTime.of(source.getClassSession().getSessionDate(), source.getClassSession().getStartTime());
        LocalDateTime start = LocalDateTime.of(session.getSessionDate(), session.getStartTime());
        var plan = enrollment.getCoursePurchase().getTrainingPlan();
        if (!start.isAfter(leaveStart)) reason = "Buổi học bù phải sau buổi nghỉ";
        else if (plan == null || !plan.getCourse().getCourseId().equals(session.getCourse().getCourseId())
                || source.getClassSession().getScheduleSnapshot().getSessionType() != session.getScheduleSnapshot().getSessionType()) reason = "Gói học không áp dụng cho buổi này";
        else if (existing.stream().anyMatch(b -> b.getClassSession().getClassSessionId().equals(session.getClassSessionId()))) reason = "Đã có booking";
        else if (existing.stream().anyMatch(b -> b.getStatus() == BookingStatus.RESERVED && b.getClassSession().getSessionDate().equals(session.getSessionDate()) && b.getClassSession().getStartTime().isBefore(session.getEndTime()) && session.getStartTime().isBefore(b.getClassSession().getEndTime()))) reason = "Trùng giờ với booking khác";
        int remaining = Math.max(session.getCourse().getCapacity() - Math.toIntExact(booked), 0);
        if (remaining == 0 && reason == null) reason = "Lớp đã đủ chỗ";
        return new StudentSessionBookingDTO.SessionOption(session.getClassSessionId(), session.getCourse().getCourseId(), session.getCourse().getName(),
                session.getSessionDate(), session.getStartTime(), session.getEndTime(), remaining, reason == null, reason);
    }
}
