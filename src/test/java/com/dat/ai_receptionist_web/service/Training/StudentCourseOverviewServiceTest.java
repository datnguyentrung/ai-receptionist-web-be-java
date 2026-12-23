package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Training.StudentCourseOverviewDTO;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.Belt;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Training.StudentCourseOverviewQueryRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentCourseOverviewQueryRepository.ActivePackageScheduleRow;
import com.dat.ai_receptionist_web.repository.Training.StudentCourseOverviewQueryRepository.HeaderRow;
import com.dat.ai_receptionist_web.repository.Training.StudentCourseOverviewQueryRepository.MonthlyAttendanceStatsRow;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StudentCourseOverviewServiceTest {
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private StudentCourseOverviewQueryRepository queryRepository;
    private PersonFaceImageUrlResolver faceImageUrlResolver;
    private CurrentAccessContextResolver contextResolver;
    private StudentEnrollmentAccessPolicy accessPolicy;
    private StudentCourseOverviewService service;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_ID);
        queryRepository = mock(StudentCourseOverviewQueryRepository.class);
        faceImageUrlResolver = mock(PersonFaceImageUrlResolver.class);
        contextResolver = mock(CurrentAccessContextResolver.class);
        accessPolicy = mock(StudentEnrollmentAccessPolicy.class);
        service = new StudentCourseOverviewService(queryRepository, faceImageUrlResolver, contextResolver, accessPolicy);
        // 2026-12-23T23:30Z -> 2026-12-24 in Asia/Ho_Chi_Minh (boundary check against UTC)
        service.setClock(Clock.fixed(Instant.parse("2026-12-23T18:30:00Z"), VN_ZONE));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void returnsAllActivePackagesWithoutLimitingOrMultiplyingStats() {
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        UUID enrollmentA = UUID.randomUUID();
        UUID enrollmentB = UUID.randomUUID();
        UUID enrollmentNoSchedule = UUID.randomUUID();
        UUID schedule1 = UUID.randomUUID();
        UUID schedule2 = UUID.randomUUID();
        LocalDate asOfDate = LocalDate.of(2026, 12, 24);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(true, false, false, false, false);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(scope);
        when(queryRepository.findHeaderAndAccess(
                TENANT_ID, courseId, personId, asOfDate,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), context, scope))
                .thenReturn(Optional.of(headerRow(courseId, personId, true, "faces/p1.jpg")));
        when(queryRepository.findActivePackagesWithSchedules(TENANT_ID, courseId, personId, asOfDate))
                .thenReturn(List.of(
                        pkgRow(enrollmentA, 3, 2, schedule1, Weekday.MONDAY, LocalDate.of(2026, 11, 1), LocalDate.of(2027, 1, 31)),
                        pkgRow(enrollmentA, 3, 2, schedule2, Weekday.WEDNESDAY, LocalDate.of(2026, 11, 1), LocalDate.of(2027, 1, 31)),
                        pkgRow(enrollmentB, 1, 3, schedule1, Weekday.MONDAY, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)),
                        pkgRow(enrollmentNoSchedule, 6, 0, null, null, LocalDate.of(2026, 10, 1), LocalDate.of(2027, 3, 31))
                ));
        // 10 total: 5 PRESENT + 1 MAKEUP + 1 LATE = 7 attended (70%), 2 ABSENT, 1 EXCUSED
        when(queryRepository.summarizeMonthlyAttendance(
                TENANT_ID, courseId, personId,
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1), context, scope))
                .thenReturn(new MonthlyAttendanceStatsRow(10, 5, 2, 1, 1, 1));
        when(faceImageUrlResolver.resolve(personId, "faces/p1.jpg")).thenReturn("https://cdn.example/p1.jpg");

        StudentCourseOverviewDTO.Response response = service.getOverview(courseId, personId, null);

        assertThat(response.asOfDate()).isEqualTo(asOfDate);
        assertThat(response.student().avatarUrl()).isEqualTo("https://cdn.example/p1.jpg");
        assertThat(response.activePackages()).hasSize(3);

        assertThat(response.activePackages().get(0).studentEnrollmentId()).isEqualTo(enrollmentA);
        assertThat(response.activePackages().get(0).schedules()).hasSize(2);
        assertThat(response.activePackages().get(0).packageLabel()).isEqualTo("Gói 3 tháng · 2 buổi/tuần");

        assertThat(response.activePackages().get(1).studentEnrollmentId()).isEqualTo(enrollmentB);
        assertThat(response.activePackages().get(1).schedules()).hasSize(1);
        assertThat(response.activePackages().get(1).packageLabel()).isEqualTo("Gói 1 tháng · 3 buổi/tuần");

        assertThat(response.activePackages().get(2).studentEnrollmentId()).isEqualTo(enrollmentNoSchedule);
        assertThat(response.activePackages().get(2).schedules()).isEmpty();
        assertThat(response.activePackages().get(2).packageLabel()).isEqualTo("Gói 6 tháng");

        assertThat(response.attendanceStats()).isEqualTo(new StudentCourseOverviewDTO.AttendanceStats(
                "2026-12", 10L, 5L, 2L, 1L, 1L, 1L, 70.0
        ));
    }

    @Test
    void pastMonthOnlyChangesAttendanceWindowNotActivePackagesDate() {
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        LocalDate asOfDate = LocalDate.of(2026, 12, 24);
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(true, false, false, false, false);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(scope);
        when(queryRepository.findHeaderAndAccess(
                TENANT_ID, courseId, personId, asOfDate,
                LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 31), context, scope))
                .thenReturn(Optional.of(headerRow(courseId, personId, true, null)));
        when(queryRepository.findActivePackagesWithSchedules(TENANT_ID, courseId, personId, asOfDate))
                .thenReturn(List.of());
        when(queryRepository.summarizeMonthlyAttendance(
                TENANT_ID, courseId, personId,
                LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1), context, scope))
                .thenReturn(MonthlyAttendanceStatsRow.empty());
        when(faceImageUrlResolver.resolve(personId, null)).thenReturn(null);

        StudentCourseOverviewDTO.Response response = service.getOverview(courseId, personId, "2025-12");

        assertThat(response.asOfDate()).isEqualTo(asOfDate);
        assertThat(response.activePackages()).isEmpty();
        assertThat(response.attendanceStats()).isEqualTo(StudentCourseOverviewDTO.AttendanceStats.empty("2025-12"));
        verify(queryRepository).findActivePackagesWithSchedules(TENANT_ID, courseId, personId, asOfDate);
        verify(queryRepository).summarizeMonthlyAttendance(
                TENANT_ID, courseId, personId,
                LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1), context, scope);
    }

    @Test
    void inaccessibleHeaderThrowsNotFoundWithoutFurtherQueries() {
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        AccessContext context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        TrainingAccessScope scope = new TrainingAccessScope(false, true, false, false, false);

        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(scope);
        when(queryRepository.findHeaderAndAccess(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(headerRow(courseId, personId, false, "faces/secret.jpg")));

        assertThatThrownBy(() -> service.getOverview(courseId, personId, "2026-12"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getErrorCode())
                .isEqualTo(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND);

        verifyNoInteractions(faceImageUrlResolver);
        verify(queryRepository).findHeaderAndAccess(eq(TENANT_ID), eq(courseId), eq(personId), any(), any(), any(), eq(context), eq(scope));
    }

    @Test
    void invalidMonthFormatThrowsBadRequest() {
        UUID courseId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();

        assertThatThrownBy(() -> service.getOverview(courseId, personId, "2026-13"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getErrorCode())
                .isEqualTo(GeneralErrorCode.INVALID_REQUEST_PARAMETER);

        assertThatThrownBy(() -> service.getOverview(courseId, personId, "2026-1"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getErrorCode())
                .isEqualTo(GeneralErrorCode.INVALID_REQUEST_PARAMETER);

        assertThatThrownBy(() -> service.getOverview(courseId, personId, "invalid"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getErrorCode())
                .isEqualTo(GeneralErrorCode.INVALID_REQUEST_PARAMETER);

        verifyNoInteractions(queryRepository, contextResolver, accessPolicy, faceImageUrlResolver);
    }

    @Test
    void missingTenantContextFailsClosed() {
        TenantContext.clear();
        assertThatThrownBy(() -> service.getOverview(UUID.randomUUID(), UUID.randomUUID(), "2026-12"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Tenant context");
    }

    @Test
    void overviewMethodUsesRepeatableReadReadOnlyTransaction() throws Exception {
        Transactional tx = StudentCourseOverviewService.class
                .getMethod("getOverview", UUID.class, UUID.class, String.class)
                .getAnnotation(Transactional.class);

        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isTrue();
        assertThat(tx.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
    }

    private static HeaderRow headerRow(UUID courseId, UUID personId, boolean canRead, String faceImagePath) {
        return new HeaderRow(
                courseId,
                "Taekwondo Cơ Bản",
                ScheduleLevel.BASIC,
                CourseStatus.ACTIVE,
                personId,
                "Nguyễn Văn A",
                true,
                "VQ_0001",
                Belt.C10,
                PersonStatus.ACTIVE,
                faceImagePath,
                canRead
        );
    }

    private static ActivePackageScheduleRow pkgRow(
            UUID enrollmentId,
            int durationMonths,
            int standardSessionsPerWeek,
            UUID scheduleId,
            Weekday weekday,
            LocalDate startDate,
            LocalDate endDate
    ) {
        return new ActivePackageScheduleRow(
                enrollmentId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                durationMonths,
                durationMonths * standardSessionsPerWeek * 4,
                0,
                standardSessionsPerWeek,
                StudentEnrollmentStatus.ACTIVE,
                startDate,
                endDate,
                scheduleId,
                scheduleId == null ? null : 1L,
                scheduleId == null ? null : "Chi nhánh 1",
                scheduleId == null ? null : "123 Đường ABC, Quận 1",
                weekday,
                scheduleId == null ? null : LocalTime.of(18, 0),
                scheduleId == null ? null : LocalTime.of(19, 30),
                scheduleId == null ? null : SessionType.STANDARD,
                scheduleId == null ? null : ScheduleStatus.ACTIVE,
                scheduleId == null ? null : startDate,
                scheduleId == null ? null : endDate
        );
    }
}
