package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Finance.EnrollmentAddonPurchase;
import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Training.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Finance.EnrollmentAddonPurchaseRepository;
import com.dat.ai_receptionist_web.repository.Training.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

/** Applies a type change atomically; callers own the transaction and schedule lock. */
@Service
@RequiredArgsConstructor
public class CourseScheduleTypeChangeService {
    private final CourseScheduleRepository schedules;
    private final ClassSessionRepository sessions;
    private final StudentEnrollmentScheduleRepository links;
    private final StudentSessionBookingRepository bookings;
    private final SessionAttendanceRepository attendance;
    private final CourseStaffAssignmentRepository staff;
    private final EnrollmentAddonPurchaseRepository addons;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    public CourseScheduleDTO.TypeChangePolicy policy(CourseSchedule schedule) {
        long enrollmentCount = links.countByCourseSchedule_CourseScheduleId(schedule.getCourseScheduleId());
        long bookingCount = bookings.countByClassSession_CourseSchedule_CourseScheduleId(schedule.getCourseScheduleId());
        LocalDate earliest = max(LocalDate.now(), schedule.getStartDate());
        return new CourseScheduleDTO.TypeChangePolicy(enrollmentCount > 0 || bookingCount > 0,
                enrollmentCount, bookingCount, earliest.with(TemporalAdjusters.next(DayOfWeek.MONDAY)));
    }

    public CourseSchedule change(CourseSchedule old, SessionType type, LocalDate effectiveFrom) {
        if (old.getSuccessorScheduleId() != null) conflict("Lịch này đã được thay thế. Hãy sửa phiên bản lịch mới.");
        if (old.getStatus() != ScheduleStatus.ACTIVE) conflict("Hãy kích hoạt lịch trước khi đổi loại buổi học.");
        List<StudentEnrollmentSchedule> affectedLinks = effectiveFrom == null ? List.of()
                : links.findForTypeChange(old.getCourseScheduleId());
        var usage = effectiveFrom == null ? schedules.findTypeChangeUsage(old.getCourseScheduleId()) : null;
        boolean hasLinks = effectiveFrom == null ? usage.getHasEnrollments()
                : !affectedLinks.isEmpty();
        // Existence is sufficient to reject an immediate change. Load details only
        // for the dated path which actually validates and migrates registrations.
        boolean hasBookings = effectiveFrom == null ? usage.getHasBookings() : bookings.existsForCourseSchedule(old.getCourseScheduleId());
        boolean used = hasLinks || hasBookings;
        if (used && effectiveFrom == null) {
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_EFFECTIVE_DATE_REQUIRED,
                    "Lịch đã có đăng ký hoặc booking. Vui lòng chọn ngày hiệu lực để giữ nguyên lịch sử.");
        }
        boolean versioned = effectiveFrom != null;
        LocalDate from = versioned ? effectiveFrom : max(LocalDate.now(), old.getStartDate());
        if (versioned && (!from.isAfter(LocalDate.now()) || !from.isAfter(old.getStartDate())
                || from.getDayOfWeek() != DayOfWeek.MONDAY)) {
            conflict("Ngày hiệu lực phải là thứ Hai trong tương lai và sau ngày bắt đầu lịch.");
        }
        if (old.getEndDate() != null && from.isAfter(old.getEndDate())) conflict("Ngày hiệu lực nằm ngoài thời hạn lịch.");

        // Lock all candidate sessions before inspecting bookings or attendance.
        LocalDateTime now = LocalDateTime.now();
        List<ClassSession> candidates = sessions.findForTypeChange(old.getCourseScheduleId(), from);
        List<ClassSession> future = candidates.stream()
                .filter(s -> s.getStatus() != SessionStatus.CANCELLED && s.getStatus() != SessionStatus.TERMINATED)
                .filter(s -> LocalDateTime.of(s.getSessionDate(), s.getStartTime()).isAfter(now)).toList();
        if (future.stream().anyMatch(s -> s.getStatus() != SessionStatus.SCHEDULED || s.isAttendanceClosed())
                || (!future.isEmpty() && attendance.existsByClassSession_ClassSessionIdIn(
                        future.stream().map(ClassSession::getClassSessionId).toList()))) {
            conflict("Có buổi học tương lai đã được xử lý hoặc điểm danh. Không thể thay đổi lịch sử của buổi đó.");
        }
        // A future-dated completed/started session must never remain on a version ending before it.
        if (versioned && candidates.stream()
                .filter(s -> s.getStatus() != SessionStatus.CANCELLED && s.getStatus() != SessionStatus.TERMINATED)
                .anyMatch(s -> !LocalDateTime.of(s.getSessionDate(), s.getStartTime()).isAfter(now))) {
            conflict("Khoảng hiệu lực chứa buổi đã bắt đầu; hãy chọn ngày hiệu lực khác.");
        }
        List<StudentSessionBooking> affectedBookings = (hasBookings || versioned)
                ? bookings.findForTypeChange(old.getCourseScheduleId(), from)
                : List.of();
        if (affectedBookings.stream().anyMatch(b -> b.getStatus() == BookingStatus.SETTLED)) {
            conflict("Có booking đã quyết toán trong khoảng đổi loại.");
        }
        validateQuota(old, type, from, affectedLinks, affectedBookings);

        CourseSchedule target = old;
        if (versioned) {
            target = CourseSchedule.builder().course(old.getCourse()).branch(old.getBranch())
                    .weekday(old.getWeekday()).startTime(old.getStartTime()).endTime(old.getEndTime())
                    .startDate(from).endDate(old.getEndDate()).status(old.getStatus()).sessionType(type).build();
            target = schedules.saveAndFlush(target);
            old.setEndDate(from.minusDays(1));
            old.setSuccessorScheduleId(target.getCourseScheduleId());
            splitLinks(affectedLinks, target, from);
            splitStaff(old, target, from);
        } else {
            old.setSessionType(type);
        }
        schedules.save(old);
        if (!future.isEmpty()) {
            sessions.bulkUpdateTypeChange(
                    future.stream().map(ClassSession::getClassSessionId).toList(),
                    target.getCourseScheduleId(),
                    type.name());
        }
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.SCHEDULE,
                    CacheDomain.SESSION,
                    CacheDomain.ENROLLMENT,
                    CacheDomain.STAFF
            );
        }
        return target;
    }

    private void validateQuota(CourseSchedule old, SessionType type, LocalDate from,
                               List<StudentEnrollmentSchedule> affectedLinks, List<StudentSessionBooking> affectedBookings) {
        Map<UUID, StudentEnrollment> enrollments = new LinkedHashMap<>();
        affectedLinks.stream().filter(l -> active(l.getStudentEnrollment())
                        && l.getStatus() == EnrollmentScheduleStatus.ACTIVE
                        && !end(l).isBefore(from))
                .forEach(l -> enrollments.put(l.getStudentEnrollment().getStudentEnrollmentId(), l.getStudentEnrollment()));
        affectedBookings.stream().filter(b -> b.getStatus() != BookingStatus.CANCELLED)
                .forEach(b -> enrollments.put(b.getEnrollment().getStudentEnrollmentId(), b.getEnrollment()));
        if (enrollments.isEmpty()) return;
        var allLinks = links.findDetailedByStudentEnrollmentIds(enrollments.keySet()).stream()
                .collect(Collectors.groupingBy(l -> l.getStudentEnrollment().getStudentEnrollmentId()));
        var allAddons = addons.findForTypeChange(enrollments.keySet()).stream()
                .collect(Collectors.groupingBy(a -> a.getStudentEnrollment().getStudentEnrollmentId()));
        var allBookings = bookings.findForTypeChangeValidation(enrollments.keySet(), from.with(DayOfWeek.MONDAY)).stream()
                .collect(Collectors.groupingBy(b -> b.getEnrollment().getStudentEnrollmentId()));
        for (var enrollment : enrollments.values()) {
            UUID id = enrollment.getStudentEnrollmentId();
            var plan = enrollment.getCoursePurchase().getTrainingPlan();
            List<StudentEnrollmentSchedule> selected = allLinks.getOrDefault(id, List.of());
            List<EnrollmentAddonPurchase> purchases = allAddons.getOrDefault(id, List.of());
            for (LocalDate day = max(from, enrollment.getStartDate()); !day.isAfter(enrollment.getEndDate()); day = day.plusDays(1)) {
                final LocalDate date = day;
                boolean changedSelection = selected.stream().anyMatch(l -> l.getCourseSchedule().getCourseScheduleId().equals(old.getCourseScheduleId()) && effective(l, date));
                if (!changedSelection) continue;
                for (SessionType t : SessionType.values()) {
                    long count = selected.stream().filter(l -> effective(l, date))
                            .filter(l -> (l.getCourseSchedule().getCourseScheduleId().equals(old.getCourseScheduleId()) ? type : l.getCourseSchedule().getSessionType()) == t).count();
                    long base = t == SessionType.REQUIRED ? plan.getRequiredSessionsPerWeek() : plan.getStandardSessionsPerWeek();
                    long limit = quota(enrollment, purchases, date, t);
                    if (count < base || count > limit) quotaConflict(id, date, t);
                }
            }
            Map<String, Long> weekly = new HashMap<>();
            for (StudentSessionBooking booking : allBookings.getOrDefault(id, List.of())) {
                if (booking.getStatus() == BookingStatus.CANCELLED) continue;
                ClassSession session = booking.getClassSession();
                SessionType targetType = projectedType(session, old, type, from);
                if (booking.getSource() == BookingSource.MAKEUP) {
                    if (booking.getLeaveRequest() == null || targetType != projectedType(booking.getLeaveRequest().getClassSession(), old, type, from)) {
                        conflict("Đổi loại làm khác loại buổi nghỉ và buổi học bù. Hãy xử lý booking học bù trước.");
                    }
                    continue;
                }
                if (booking.getAddonPurchase() != null && targetType != SessionType.STANDARD) quotaConflict(id, session.getSessionDate(), targetType);
                LocalDate week = session.getSessionDate().with(DayOfWeek.MONDAY);
                String key = week + ":" + targetType;
                long count = weekly.merge(key, 1L, Long::sum);
                if (count > quota(enrollment, purchases, week, targetType)) quotaConflict(id, week, targetType);
            }
        }
    }

    private static long quota(StudentEnrollment enrollment, List<EnrollmentAddonPurchase> addons, LocalDate date, SessionType type) {
        var plan = enrollment.getCoursePurchase().getTrainingPlan();
        if (type == SessionType.REQUIRED) return plan.getRequiredSessionsPerWeek();
        LocalDate week = date.with(DayOfWeek.MONDAY);
        return (long) plan.getStandardSessionsPerWeek() + addons.stream()
                .filter(a -> !a.getEffectiveWeekStart().isAfter(week.plusDays(6)) && !a.getEffectiveTo().isBefore(week))
                .mapToLong(a -> a.getAddon().getExtraSessionsPerWeek()).sum();
    }

    private static SessionType projectedType(ClassSession session, CourseSchedule old, SessionType type, LocalDate from) {
        return session.getStatus() == SessionStatus.SCHEDULED
                && session.getCourseSchedule().getCourseScheduleId().equals(old.getCourseScheduleId()) && !session.getSessionDate().isBefore(from)
                ? type : session.getScheduleSnapshot().getSessionType();
    }

    private void splitLinks(List<StudentEnrollmentSchedule> affected, CourseSchedule target, LocalDate from) {
        for (var link : affected) {
            if (!active(link.getStudentEnrollment()) || link.getStatus() != EnrollmentScheduleStatus.ACTIVE || end(link).isBefore(from)) continue;
            LocalDate start = link.getEffectiveFrom() == null ? link.getStudentEnrollment().getStartDate() : link.getEffectiveFrom();
            if (!start.isBefore(from)) {
                link.setCourseSchedule(target);
            } else {
                links.save(StudentEnrollmentSchedule.builder().studentEnrollment(link.getStudentEnrollment()).courseSchedule(target)
                        .effectiveFrom(from).effectiveTo(link.getEffectiveTo()).status(link.getStatus()).build());
                link.setEffectiveTo(from.minusDays(1));
            }
        }
        links.saveAll(affected);
    }

    private void splitStaff(CourseSchedule old, CourseSchedule target, LocalDate from) {
        List<CourseStaffAssignment> assignments = staff.findByCourseSchedule_CourseScheduleId(old.getCourseScheduleId());
        for (var assignment : assignments) {
            if (assignment.getEndDate() != null && assignment.getEndDate().isBefore(from)) continue;
            if (assignment.getAssignmentStatus() == CourseStaffAssignmentStatus.CANCELLED) continue;
            if (!assignment.getStartDate().isBefore(from)) {
                assignment.setCourseSchedule(target);
            } else {
                staff.save(CourseStaffAssignment.builder().staffPerson(assignment.getStaffPerson()).courseSchedule(target)
                        .assignmentType(assignment.getAssignmentType()).startDate(from).endDate(assignment.getEndDate())
                        .assignmentStatus(assignment.getAssignmentStatus()).note(assignment.getNote()).build());
                assignment.setEndDate(from.minusDays(1));
            }
        }
        staff.saveAll(assignments);
    }

    private static boolean active(StudentEnrollment e) {
        return e.getStatus() == StudentEnrollmentStatus.ACTIVE || e.getStatus() == StudentEnrollmentStatus.PENDING_START;
    }
    private static LocalDate end(StudentEnrollmentSchedule l) {
        LocalDate enrollmentEnd = l.getStudentEnrollment().getEndDate();
        return l.getEffectiveTo() == null || l.getEffectiveTo().isAfter(enrollmentEnd) ? enrollmentEnd : l.getEffectiveTo();
    }
    private static boolean effective(StudentEnrollmentSchedule l, LocalDate date) {
        return l.getStatus() == EnrollmentScheduleStatus.ACTIVE
                && (l.getEffectiveFrom() == null || !l.getEffectiveFrom().isAfter(date)) && !end(l).isBefore(date)
                && !l.getCourseSchedule().getStartDate().isAfter(date)
                && (l.getCourseSchedule().getEndDate() == null || !l.getCourseSchedule().getEndDate().isBefore(date));
    }
    private static LocalDate max(LocalDate a, LocalDate b) { return a.isAfter(b) ? a : b; }
    private static void conflict(String message) { throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, message); }
    private static void quotaConflict(UUID id, LocalDate date, SessionType type) {
        throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_QUOTA_CONFLICT,
                "Đổi loại làm sai quota " + type + " của đăng ký " + id + " từ " + date + ". Hãy đổi lịch thay thế hoặc chọn ngày sau khi đăng ký kết thúc.");
    }
}
