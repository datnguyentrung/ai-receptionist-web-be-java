package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.enums.Training.*;
import com.dat.ai_receptionist_web.repository.Training.*;
import com.dat.ai_receptionist_web.service.Security.access.*;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LeaveRequestReconciliationServiceTest {
    LeaveRequestRepository requests = mock(LeaveRequestRepository.class);
    StudentSessionBookingRepository bookings = mock(StudentSessionBookingRepository.class);
    SessionAttendanceRepository attendance = mock(SessionAttendanceRepository.class);
    LeaveRequestService leave = mock(LeaveRequestService.class);
    CurrentAccessContextResolver access = mock(CurrentAccessContextResolver.class);
    LeaveRequestReconciliationService service = new LeaveRequestReconciliationService(requests, bookings, attendance, leave, access);
    UUID id = UUID.randomUUID(), personId = UUID.randomUUID();
    Person person = Person.builder().personId(personId).build();
    StudentEnrollment enrollment = StudentEnrollment.builder().studentEnrollmentId(UUID.randomUUID()).studentPerson(person).build();
    ClassSession source = ClassSession.builder().classSessionId(UUID.randomUUID()).sessionDate(LocalDate.now().plusDays(4)).build();
    ClassSession target = ClassSession.builder().classSessionId(UUID.randomUUID()).sessionDate(LocalDate.now().plusDays(2)).startTime(LocalTime.NOON).build();
    LeaveRequest request = new LeaveRequest();
    @BeforeEach void setup() {
        when(access.current()).thenReturn(new AccessContext(UUID.randomUUID(), null, personId, null, Set.of("SYSTEM_ADMIN"), Set.of()));
        request.setLeaveRequestId(id); request.setPerson(person); request.setStudentEnrollment(enrollment);
        request.setClassSession(source); request.setMakeupClassSession(target); request.setStatus(LeaveRequestStatus.APPROVED);
        when(requests.findByIdForUpdate(id)).thenReturn(Optional.of(request));
        when(requests.findDetailedById(id)).thenReturn(Optional.of(request));
    }
    @Test void dryRunReportsMissingRecordsWithoutWriting() {
        var report = service.reconcile(id, true);
        assertThat(report.status()).isEqualTo("REPAIRABLE");
        assertThat(report.issues()).containsExactly("SOURCE_BOOKING", "MAKEUP_BOOKING", "EXCUSED_ATTENDANCE");
        verify(bookings, never()).save(any()); verify(attendance, never()).save(any());
        verify(requests, never()).findByIdForUpdate(any());
        verify(leave, never()).lockParticipation(any());
    }
    @Test void applyIsIdempotentAndDoesNotFabricateMakeupAttendance() {
        Map<UUID, StudentSessionBooking> stored = new HashMap<>();
        when(bookings.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(any(), any()))
                .thenAnswer(i -> Optional.ofNullable(stored.get(i.getArgument(1))));
        when(bookings.save(any())).thenAnswer(i -> {
            StudentSessionBooking b = i.getArgument(0); stored.put(b.getClassSession().getClassSessionId(), b); return b;
        });
        AtomicBoolean recorded = new AtomicBoolean();
        when(attendance.existsByClassSession_ClassSessionIdAndPerson_PersonId(source.getClassSessionId(), personId))
                .thenAnswer(i -> recorded.get());
        when(attendance.save(any())).thenAnswer(i -> {
            SessionAttendance a = i.getArgument(0);
            assertThat(a.getAttendanceStatus()).isEqualTo(AttendanceStatus.EXCUSED);
            assertThat(a.getClassSession()).isSameAs(source);
            assertThat(a.getCheckInTime()).isNull(); recorded.set(true); return a;
        });
        assertThat(service.reconcile(id, false).status()).isEqualTo("REPAIRED");
        assertThat(stored.get(source.getClassSessionId()).getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(stored.get(target.getClassSessionId()).getStatus()).isEqualTo(BookingStatus.RESERVED);
        assertThat(service.reconcile(id, false).status()).isEqualTo("CONSISTENT");
        verify(bookings, times(2)).save(any()); verify(attendance, times(1)).save(any());
    }
    @Test void missingPastMakeupRequiresHumanReviewWithoutPartialRepair() {
        target.setSessionDate(LocalDate.now().minusDays(1));
        assertThat(service.reconcile(id, false).issues()).containsExactly("MISSING_PAST_MAKEUP_BOOKING");
        verify(bookings, never()).save(any()); verify(attendance, never()).save(any());
    }
    @Test void conflictingAttendanceCannotBeOverwritten() {
        when(attendance.existsByClassSession_ClassSessionIdAndPerson_PersonIdAndAttendanceStatusNot(
                source.getClassSessionId(), personId, AttendanceStatus.EXCUSED)).thenReturn(true);
        assertThat(service.reconcile(id, false).issues()).containsExactly("CONFLICTING_SOURCE_ATTENDANCE");
        verify(bookings, never()).save(any());
    }
    @Test void cancelledMakeupIsNeverReactivated() {
        var booking = StudentSessionBooking.builder().source(BookingSource.MAKEUP).leaveRequest(request).status(BookingStatus.CANCELLED).build();
        when(bookings.findByEnrollment_StudentEnrollmentIdAndClassSession_ClassSessionId(enrollment.getStudentEnrollmentId(), target.getClassSessionId()))
                .thenReturn(Optional.of(booking));
        assertThat(service.reconcile(id, false).issues()).containsExactly("MAKEUP_BOOKING_CANCELLED");
        verify(bookings, never()).save(any());
    }
    @Test void nonAdminCannotScanOrRepair() {
        when(access.current()).thenReturn(new AccessContext(UUID.randomUUID(), null, personId, null, Set.of(), Set.of()));
        assertThatThrownBy(() -> service.reconcile(id, false)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verifyNoInteractions(requests, bookings, attendance);
    }
    @Test void forfeitRepairCreatesSettledSourceAndNoMakeup() {
        var cacheInvalidator = mock(com.dat.ai_receptionist_web.cache.CacheInvalidator.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);
        UUID tenantId = UUID.randomUUID();
        request.setTenantId(tenantId);
        request.setMakeupClassSession(null); request.setAcceptForfeit(true);
        assertThat(service.reconcile(id, false).applied()).containsExactly("SOURCE_BOOKING", "EXCUSED_ATTENDANCE");
        var captor = org.mockito.ArgumentCaptor.forClass(StudentSessionBooking.class);
        verify(bookings).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(BookingStatus.SETTLED);
        verify(cacheInvalidator).bumpEpochAfterCommit(
                tenantId,
                com.dat.ai_receptionist_web.cache.CacheDomain.ENROLLMENT,
                com.dat.ai_receptionist_web.cache.CacheDomain.SESSION,
                com.dat.ai_receptionist_web.cache.CacheDomain.ATTENDANCE
        );
    }
}
