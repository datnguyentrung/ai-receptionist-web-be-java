package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.domain.Finance.*;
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
import org.junit.jupiter.api.Test;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CourseScheduleTypeChangeServiceTest {
    final CourseScheduleRepository schedules = mock(CourseScheduleRepository.class);
    final ClassSessionRepository sessions = mock(ClassSessionRepository.class);
    final StudentEnrollmentScheduleRepository links = mock(StudentEnrollmentScheduleRepository.class);
    final StudentSessionBookingRepository bookings = mock(StudentSessionBookingRepository.class);
    final SessionAttendanceRepository attendance = mock(SessionAttendanceRepository.class);
    final CourseStaffAssignmentRepository staff = mock(CourseStaffAssignmentRepository.class);
    final EnrollmentAddonPurchaseRepository addons = mock(EnrollmentAddonPurchaseRepository.class);
    final CourseScheduleTypeChangeService service = new CourseScheduleTypeChangeService(schedules, sessions, links, bookings, attendance, staff, addons);
    {
        when(schedules.findTypeChangeUsage(any())).thenAnswer(inv -> new CourseScheduleRepository.TypeChangeUsage() {
            public boolean getHasEnrollments() { return links.existsByCourseSchedule_CourseScheduleId(inv.getArgument(0)); }
            public boolean getHasBookings() { return bookings.existsForCourseSchedule(inv.getArgument(0)); }
        });
    }

    final LocalDate cut = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    final CourseSchedule old = CourseSchedule.builder().courseScheduleId(UUID.randomUUID())
            .course(Course.builder().courseId(UUID.randomUUID()).build())
            .branch(com.dat.ai_receptionist_web.domain.Core.Branch.builder().branchId(1L).build())
            .weekday(com.dat.ai_receptionist_web.enums.Core.Weekday.MONDAY)
            .startTime(LocalTime.NOON).endTime(LocalTime.of(13, 0))
            .startDate(LocalDate.now().minusMonths(1)).status(ScheduleStatus.ACTIVE).sessionType(SessionType.STANDARD).build();

    ClassSession session(LocalDate date) {
        return ClassSession.builder().classSessionId(UUID.randomUUID()).course(old.getCourse()).courseSchedule(old)
                .sessionDate(date).startTime(LocalTime.NOON).endTime(LocalTime.of(13, 0)).status(SessionStatus.SCHEDULED)
                .scheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.STANDARD).build()).build();
    }
    StudentEnrollment enrollment(int required, int standard) {
        var plan = TrainingPlan.builder().course(old.getCourse()).requiredSessionsPerWeek(required).standardSessionsPerWeek(standard).build();
        return StudentEnrollment.builder().studentEnrollmentId(UUID.randomUUID()).status(StudentEnrollmentStatus.ACTIVE)
                .startDate(old.getStartDate()).endDate(cut.plusWeeks(2))
                .coursePurchase(CoursePurchase.builder().trainingPlan(plan).build()).build();
    }
    StudentEnrollmentSchedule link(StudentEnrollment e, CourseSchedule schedule) {
        return StudentEnrollmentSchedule.builder().studentEnrollmentScheduleId(UUID.randomUUID())
                .studentEnrollment(e).courseSchedule(schedule).effectiveFrom(e.getStartDate()).effectiveTo(e.getEndDate()).build();
    }
    void generateSuccessor() {
        when(schedules.saveAndFlush(any())).thenAnswer(inv -> {
            CourseSchedule target = inv.getArgument(0); target.setCourseScheduleId(UUID.randomUUID()); return target;
        });
    }

    @Test void changesUnusedGeneratedScheduleImmediatelyAndPreservesPastSnapshot() {
        var future = session(cut);
        var past = session(LocalDate.now().minusDays(1));
        when(sessions.findForTypeChange(eq(old.getCourseScheduleId()), any())).thenReturn(List.of(future, past));
        assertThat(service.change(old, SessionType.REQUIRED, null)).isSameAs(old);
        assertThat(old.getSessionType()).isEqualTo(SessionType.REQUIRED);
        assertThat(past.getScheduleSnapshot().getSessionType()).isEqualTo(SessionType.STANDARD);
        verify(sessions).bulkUpdateTypeChange(List.of(future.getClassSessionId()), old.getCourseScheduleId(), SessionType.REQUIRED.name());
        verify(schedules, never()).saveAndFlush(any());
        verify(links, never()).findForTypeChange(any());
    }

    @Test void requiresDateForEitherEnrollmentHistoryOrBookingHistory() {
        when(bookings.existsForCourseSchedule(any())).thenReturn(true);
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(CatalogErrorCode.COURSE_SCHEDULE_EFFECTIVE_DATE_REQUIRED));
        when(bookings.existsForCourseSchedule(any())).thenReturn(false);
        when(links.existsByCourseSchedule_CourseScheduleId(any())).thenReturn(true);
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, null)).isInstanceOf(ApiException.class);
        verify(schedules, never()).save(any());
    }

    @Test void preservesCancelledFutureSessionsWithoutBlockingUnusedScheduleChanges() {
        var cancelled = session(cut); cancelled.setStatus(SessionStatus.CANCELLED);
        var future = session(cut.plusDays(1));
        when(sessions.findForTypeChange(any(), any())).thenReturn(List.of(cancelled, future));
        service.change(old, SessionType.REQUIRED, null);
        assertThat(cancelled.getScheduleSnapshot().getSessionType()).isEqualTo(SessionType.STANDARD);
        verify(sessions).bulkUpdateTypeChange(List.of(future.getClassSessionId()), old.getCourseScheduleId(), SessionType.REQUIRED.name());
    }

    @Test void versionsExpiredEnrollmentHistoryWithoutRewritingIt() {
        generateSuccessor();
        var e = enrollment(0, 1); e.setEndDate(cut.minusDays(1));
        var history = link(e, old);
        when(links.findForTypeChange(any())).thenReturn(List.of(history));
        var future = session(cut);
        when(sessions.findForTypeChange(any(), any())).thenReturn(List.of(future));
        var target = service.change(old, SessionType.REQUIRED, cut);
        assertThat(old.getSessionType()).isEqualTo(SessionType.STANDARD);
        assertThat(old.getEndDate()).isEqualTo(cut.minusDays(1));
        assertThat(old.getSuccessorScheduleId()).isEqualTo(target.getCourseScheduleId());
        assertThat(history.getCourseSchedule()).isSameAs(old);
        verify(sessions).bulkUpdateTypeChange(List.of(future.getClassSessionId()), target.getCourseScheduleId(), SessionType.REQUIRED.name());
        assertThat(target.getStartDate()).isEqualTo(cut);
        assertThat(target.getSessionType()).isEqualTo(SessionType.REQUIRED);
    }

    @Test void rejectsQuotaViolationBeforeWritingAnything() {
        var e = enrollment(0, 1); var selected = link(e, old);
        when(links.findForTypeChange(any())).thenReturn(List.of(selected));
        when(links.findDetailedByStudentEnrollmentIds(any())).thenReturn(List.of(selected));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(CatalogErrorCode.COURSE_SCHEDULE_QUOTA_CONFLICT));
        assertThat(old.getEndDate()).isNull();
        assertThat(old.getSessionType()).isEqualTo(SessionType.STANDARD);
        verify(schedules, never()).saveAndFlush(any());
        verify(links, never()).save(any());
    }

    @Test void splitsCompatibleEnrollmentAndStaffPeriodsAndKeepsBookingIdentity() {
        generateSuccessor();
        // Existing selection has an extra STANDARD slot and an unfilled REQUIRED slot.
        var e = enrollment(1, 1); var selected = link(e, old);
        var another = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(old.getCourse())
                .startDate(old.getStartDate()).sessionType(SessionType.STANDARD).build();
        var remaining = link(e, another);
        when(links.findForTypeChange(any())).thenReturn(List.of(selected));
        when(links.findDetailedByStudentEnrollmentIds(any())).thenReturn(List.of(selected, remaining));
        var assignment = CourseStaffAssignment.builder().courseSchedule(old).startDate(old.getStartDate())
                .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE).assignmentType(AssignmentType.PRIMARY_COACH).build();
        when(staff.findByCourseSchedule_CourseScheduleId(any())).thenReturn(List.of(assignment));
        var future = session(cut);
        var booking = StudentSessionBooking.builder().studentSessionBookingId(UUID.randomUUID()).enrollment(e)
                .classSession(future).status(BookingStatus.RESERVED).source(BookingSource.RECURRING).build();
        when(sessions.findForTypeChange(any(), any())).thenReturn(List.of(future));
        when(bookings.findForTypeChange(any(), any())).thenReturn(List.of(booking));
        when(bookings.findForTypeChangeValidation(any(), any())).thenReturn(List.of(booking));
        var target = service.change(old, SessionType.REQUIRED, cut);
        assertThat(selected.getEffectiveTo()).isEqualTo(cut.minusDays(1));
        assertThat(selected.getCourseSchedule()).isSameAs(old);
        assertThat(assignment.getEndDate()).isEqualTo(cut.minusDays(1));
        assertThat(booking.getClassSession()).isSameAs(future);
        verify(sessions).bulkUpdateTypeChange(List.of(future.getClassSessionId()), target.getCourseScheduleId(), SessionType.REQUIRED.name());
        verify(links).save(argThat(l -> l.getCourseSchedule() == target && l.getEffectiveFrom().equals(cut)));
        verify(staff).save(argThat(a -> a.getCourseSchedule() == target && a.getStartDate().equals(cut)));
    }

    @Test void checksLaterSelectionBoundariesNotJustEffectiveDate() {
        var e = enrollment(1, 1); var selected = link(e, old);
        var another = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).startDate(old.getStartDate()).sessionType(SessionType.STANDARD).build();
        var expires = link(e, another); expires.setEffectiveTo(cut.plusDays(2));
        when(links.findForTypeChange(any())).thenReturn(List.of(selected));
        when(links.findDetailedByStudentEnrollmentIds(any())).thenReturn(List.of(selected, expires));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut)).isInstanceOf(ApiException.class);
        verify(schedules, never()).saveAndFlush(any());
    }

    @Test void preservesAttendanceAndSettledBookings() {
        when(sessions.findForTypeChange(any(), any())).thenReturn(List.of(session(cut)));
        when(attendance.existsByClassSession_ClassSessionIdIn(any())).thenReturn(true);
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, null)).isInstanceOf(ApiException.class);
        when(attendance.existsByClassSession_ClassSessionIdIn(any())).thenReturn(false);
        when(bookings.findForTypeChange(any(), any())).thenReturn(List.of(StudentSessionBooking.builder().status(BookingStatus.SETTLED).build()));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut)).isInstanceOf(ApiException.class);
        verify(schedules, never()).save(any());
    }

    @Test void rejectsPastMidweekOutOfRangeAndSupersededChanges() {
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, LocalDate.now())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut.plusDays(1))).isInstanceOf(ApiException.class);
        old.setEndDate(cut.minusDays(1));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut)).isInstanceOf(ApiException.class);
        old.setSuccessorScheduleId(UUID.randomUUID());
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut)).isInstanceOf(ApiException.class);
    }

    @Test void rejectsProjectedBookingsAboveTheNewTypeQuota() {
        var e = enrollment(0, 1);
        var changed = StudentSessionBooking.builder().enrollment(e).classSession(session(cut))
                .status(BookingStatus.RESERVED).source(BookingSource.RECURRING).build();
        when(bookings.findForTypeChange(any(), any())).thenReturn(List.of(changed));
        when(bookings.findForTypeChangeValidation(any(), any())).thenReturn(List.of(changed));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(CatalogErrorCode.COURSE_SCHEDULE_QUOTA_CONFLICT));
        verify(schedules, never()).saveAndFlush(any());
    }

    @Test void refusesToChangeTheTypeOfAMakeupSourceWithoutItsMakeupSession() {
        var e = enrollment(1, 1);
        var source = session(cut);
        var otherSchedule = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).sessionType(SessionType.STANDARD).build();
        var makeupSession = session(cut.plusDays(1)); makeupSession.setCourseSchedule(otherSchedule);
        var leave = new LeaveRequest(); leave.setClassSession(source);
        var makeup = StudentSessionBooking.builder().enrollment(e).classSession(makeupSession).leaveRequest(leave)
                .status(BookingStatus.RESERVED).source(BookingSource.MAKEUP).build();
        when(bookings.findForTypeChange(any(), any())).thenReturn(List.of(makeup));
        when(bookings.findForTypeChangeValidation(any(), any())).thenReturn(List.of(makeup));
        assertThatThrownBy(() -> service.change(old, SessionType.REQUIRED, cut)).isInstanceOf(ApiException.class);
        verify(schedules, never()).saveAndFlush(any());
    }

    @Test void policySuggestsMondayAfterTheScheduleStart() {
        old.setStartDate(cut.plusDays(2));
        when(bookings.countByClassSession_CourseSchedule_CourseScheduleId(any())).thenReturn(2L);
        CourseScheduleDTO.TypeChangePolicy policy = service.policy(old);
        assertThat(policy.requiresEffectiveDate()).isTrue();
        assertThat(policy.suggestedEffectiveFrom()).isEqualTo(cut.plusWeeks(1));
    }

    @Test void splitLinksAndSplitStaffKeepSameCourseIdAndPreserveExactUnionOfIntervals() {
        generateSuccessor();
        var e = enrollment(1, 1);
        var splitLink = link(e, old);
        var another = CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(old.getCourse())
                .startDate(old.getStartDate()).sessionType(SessionType.STANDARD).build();
        var remaining = link(e, another);

        var futureOnlyEnrollment = enrollment(1, 1);
        futureOnlyEnrollment.setStartDate(cut);
        var futureLink = StudentEnrollmentSchedule.builder()
                .studentEnrollmentScheduleId(UUID.randomUUID())
                .studentEnrollment(futureOnlyEnrollment)
                .courseSchedule(old)
                .effectiveFrom(cut)
                .effectiveTo(cut.plusWeeks(2))
                .status(EnrollmentScheduleStatus.ACTIVE)
                .build();
        var futureRemaining = link(futureOnlyEnrollment, another);

        when(links.findForTypeChange(any())).thenReturn(List.of(splitLink, futureLink));
        when(links.findDetailedByStudentEnrollmentIds(any())).thenReturn(List.of(splitLink, remaining, futureLink, futureRemaining));

        var unboundedStaff = CourseStaffAssignment.builder()
                .courseSchedule(old).startDate(old.getStartDate()).endDate(null)
                .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE).assignmentType(AssignmentType.PRIMARY_COACH).build();
        var boundedStaff = CourseStaffAssignment.builder()
                .courseSchedule(old).startDate(old.getStartDate()).endDate(cut.plusWeeks(3))
                .assignmentStatus(CourseStaffAssignmentStatus.PENDING).assignmentType(AssignmentType.ASSISTANT_COACH).build();
        var futureStaff = CourseStaffAssignment.builder()
                .courseSchedule(old).startDate(cut.plusDays(1)).endDate(cut.plusWeeks(4))
                .assignmentStatus(CourseStaffAssignmentStatus.ACTIVE).assignmentType(AssignmentType.TEACHING_ASSISTANT).build();
        var cancelledStaff = CourseStaffAssignment.builder()
                .courseSchedule(old).startDate(old.getStartDate()).endDate(null)
                .assignmentStatus(CourseStaffAssignmentStatus.CANCELLED).assignmentType(AssignmentType.MANAGER).build();
        var endedBeforeCutStaff = CourseStaffAssignment.builder()
                .courseSchedule(old).startDate(old.getStartDate()).endDate(cut.minusDays(1))
                .assignmentStatus(CourseStaffAssignmentStatus.ENDED).assignmentType(AssignmentType.ASSISTANT_COACH).build();

        when(staff.findByCourseSchedule_CourseScheduleId(old.getCourseScheduleId()))
                .thenReturn(List.of(unboundedStaff, boundedStaff, futureStaff, cancelledStaff, endedBeforeCutStaff));

        List<StudentEnrollmentSchedule> newlySavedLinks = new ArrayList<>();
        when(links.save(any())).thenAnswer(inv -> {
            StudentEnrollmentSchedule saved = inv.getArgument(0);
            newlySavedLinks.add(saved);
            return saved;
        });
        List<CourseStaffAssignment> newlySavedStaff = new ArrayList<>();
        when(staff.save(any())).thenAnswer(inv -> {
            CourseStaffAssignment saved = inv.getArgument(0);
            newlySavedStaff.add(saved);
            return saved;
        });

        CourseSchedule target = service.change(old, SessionType.REQUIRED, cut);

        // Both schedules keep exact same courseId
        assertThat(target.getCourse().getCourseId()).isEqualTo(old.getCourse().getCourseId());

        // splitLinks: [oldStart, cut-1] U [cut, e.endDate] = [oldStart, e.endDate]
        assertThat(splitLink.getCourseSchedule()).isSameAs(old);
        assertThat(splitLink.getEffectiveFrom()).isEqualTo(e.getStartDate());
        assertThat(splitLink.getEffectiveTo()).isEqualTo(cut.minusDays(1));
        assertThat(newlySavedLinks).hasSize(1);
        assertThat(newlySavedLinks.get(0).getCourseSchedule()).isSameAs(target);
        assertThat(newlySavedLinks.get(0).getEffectiveFrom()).isEqualTo(cut);
        assertThat(newlySavedLinks.get(0).getEffectiveTo()).isEqualTo(e.getEndDate());
        // futureLink starting on cut is repointed without changing dates
        assertThat(futureLink.getCourseSchedule()).isSameAs(target);
        assertThat(futureLink.getEffectiveFrom()).isEqualTo(cut);
        assertThat(futureLink.getEffectiveTo()).isEqualTo(cut.plusWeeks(2));

        // splitStaff: exact disjoint union for unbounded and bounded; future repointed; cancelled/ended untouched
        assertThat(unboundedStaff.getCourseSchedule()).isSameAs(old);
        assertThat(unboundedStaff.getEndDate()).isEqualTo(cut.minusDays(1));
        assertThat(boundedStaff.getCourseSchedule()).isSameAs(old);
        assertThat(boundedStaff.getEndDate()).isEqualTo(cut.minusDays(1));
        assertThat(futureStaff.getCourseSchedule()).isSameAs(target);
        assertThat(futureStaff.getStartDate()).isEqualTo(cut.plusDays(1));
        assertThat(futureStaff.getEndDate()).isEqualTo(cut.plusWeeks(4));
        assertThat(cancelledStaff.getCourseSchedule()).isSameAs(old);
        assertThat(cancelledStaff.getEndDate()).isNull();
        assertThat(endedBeforeCutStaff.getCourseSchedule()).isSameAs(old);
        assertThat(endedBeforeCutStaff.getEndDate()).isEqualTo(cut.minusDays(1));

        assertThat(newlySavedStaff).hasSize(2);
        assertThat(newlySavedStaff.get(0).getCourseSchedule()).isSameAs(target);
        assertThat(newlySavedStaff.get(0).getStartDate()).isEqualTo(cut);
        assertThat(newlySavedStaff.get(0).getEndDate()).isNull();
        assertThat(newlySavedStaff.get(1).getCourseSchedule()).isSameAs(target);
        assertThat(newlySavedStaff.get(1).getStartDate()).isEqualTo(cut);
        assertThat(newlySavedStaff.get(1).getEndDate()).isEqualTo(cut.plusWeeks(3));
    }
}
