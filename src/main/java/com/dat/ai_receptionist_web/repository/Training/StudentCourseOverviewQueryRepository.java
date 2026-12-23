package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.Belt;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Projection-only read interface for the student-in-course overview.
 * All queries are executed directly against the primary database with explicit tenant predicates
 * (in addition to PostgreSQL RLS) and without hydrating JPA entity graphs.
 */
public interface StudentCourseOverviewQueryRepository {

    Optional<HeaderRow> findHeaderAndAccess(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate asOfDate,
            LocalDate monthStart,
            LocalDate monthEnd,
            AccessContext context,
            TrainingAccessScope scope
    );

    List<ActivePackageScheduleRow> findActivePackagesWithSchedules(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate asOfDate
    );

    MonthlyAttendanceStatsRow summarizeMonthlyAttendance(
            UUID tenantId,
            UUID courseId,
            UUID personId,
            LocalDate monthStart,
            LocalDate nextMonthStart,
            AccessContext context,
            TrainingAccessScope scope
    );

    record HeaderRow(
            UUID courseId,
            String courseName,
            ScheduleLevel courseLevel,
            CourseStatus courseStatus,
            UUID personId,
            String fullName,
            Boolean gender,
            String personCode,
            Belt currentBelt,
            PersonStatus personStatus,
            String faceImagePath,
            boolean canRead
    ) {
    }

    /**
     * Flat row representing one active enrollment joined with an optional active/effective schedule.
     * When an enrollment belongs to the course but has no currently effective schedule link,
     * {@code courseScheduleId} and the remaining schedule columns are {@code null}.
     */
    record ActivePackageScheduleRow(
            UUID studentEnrollmentId,
            UUID coursePurchaseId,
            UUID trainingPlanId,
            int durationMonths,
            int includedSessionCount,
            int requiredSessionsPerWeek,
            int standardSessionsPerWeek,
            StudentEnrollmentStatus status,
            LocalDate startDate,
            LocalDate endDate,
            UUID courseScheduleId,
            Long branchId,
            String branchName,
            String branchAddress,
            Weekday weekday,
            LocalTime startTime,
            LocalTime endTime,
            SessionType sessionType,
            ScheduleStatus scheduleStatus,
            LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {
    }

    record MonthlyAttendanceStatsRow(
            long totalRecords,
            long presentCount,
            long absentCount,
            long excusedCount,
            long makeupCount,
            long lateCount
    ) {
        public static MonthlyAttendanceStatsRow empty() {
            return new MonthlyAttendanceStatsRow(0L, 0L, 0L, 0L, 0L, 0L);
        }
    }
}
