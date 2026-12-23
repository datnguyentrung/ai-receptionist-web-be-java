package com.dat.ai_receptionist_web.dto.Training;

import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.Belt;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Projection contract for the student-in-course overview endpoint.
 * Intentionally excludes wallet/finance history, paginated attendance rows,
 * evaluations, and learning progress outside the overview contract.
 */
public final class StudentCourseOverviewDTO {
    private StudentCourseOverviewDTO() {
    }

    public record Response(
            StudentSummary student,
            CourseSummary course,
            LocalDate asOfDate,
            List<ActivePackage> activePackages,
            AttendanceStats attendanceStats
    ) {
    }

    public record StudentSummary(
            UUID personId,
            String fullName,
            Boolean gender,
            String personCode,
            Belt currentBelt,
            PersonStatus status,
            String avatarUrl
    ) {
    }

    public record CourseSummary(
            UUID courseId,
            String name,
            ScheduleLevel level,
            CourseStatus status
    ) {
    }

    /**
     * One active enrollment in the course as of {@code asOfDate}.
     * {@code packageLabel} is derived from the current {@code TrainingPlan} configuration,
     * not a snapshot captured at purchase time.
     */
    public record ActivePackage(
            UUID studentEnrollmentId,
            UUID coursePurchaseId,
            UUID trainingPlanId,
            String packageLabel,
            int durationMonths,
            int includedSessionCount,
            int requiredSessionsPerWeek,
            int standardSessionsPerWeek,
            StudentEnrollmentStatus status,
            LocalDate startDate,
            LocalDate endDate,
            List<PackageSchedule> schedules
    ) {
    }

    public record PackageSchedule(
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

    /**
     * Aggregated attendance counts for one person + course + month across all renewals.
     * {@code totalRecords} is the number of attendance records (not planned sessions).
     * {@code attendanceRate} follows {@code (PRESENT + MAKEUP + LATE) / totalRecords * 100}.
     */
    public record AttendanceStats(
            String month,
            long totalRecords,
            long presentCount,
            long absentCount,
            long excusedCount,
            long makeupCount,
            long lateCount,
            double attendanceRate
    ) {
        public static AttendanceStats empty(String month) {
            return new AttendanceStats(month, 0L, 0L, 0L, 0L, 0L, 0L, 0.0);
        }
    }
}
