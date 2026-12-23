package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Training.StudentCourseOverviewDTO;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Deep read-only module returning the full student-in-course overview directly from primary DB.
 * Uses {@link Isolation#REPEATABLE_READ} so the header/access check, active packages projection,
 * and monthly attendance aggregate observe a single consistent MVCC snapshot.
 */
@Service
@RequiredArgsConstructor
public class StudentCourseOverviewService {
    static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Pattern STRICT_YEAR_MONTH = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    private final StudentCourseOverviewQueryRepository overviewQueryRepository;
    private final PersonFaceImageUrlResolver faceImageUrlResolver;
    private final CurrentAccessContextResolver currentAccessContextResolver;
    private final StudentEnrollmentAccessPolicy accessPolicy;
    private Clock clock = Clock.system(DEFAULT_ZONE);

    void setClock(Clock clock) {
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StudentCourseOverviewDTO.Response getOverview(UUID courseId, UUID personId, String month) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate asOfDate = LocalDate.now(clock.withZone(DEFAULT_ZONE));
        YearMonth targetMonth = resolveMonth(month, asOfDate);
        LocalDate monthStart = targetMonth.atDay(1);
        LocalDate nextMonthStart = targetMonth.plusMonths(1).atDay(1);
        LocalDate monthEnd = targetMonth.atEndOfMonth();

        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);

        HeaderRow header = overviewQueryRepository
                .findHeaderAndAccess(tenantId, courseId, personId, asOfDate, monthStart, monthEnd, context, scope)
                .filter(HeaderRow::canRead)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));

        List<ActivePackageScheduleRow> packageRows =
                overviewQueryRepository.findActivePackagesWithSchedules(tenantId, courseId, personId, asOfDate);
        MonthlyAttendanceStatsRow statsRow =
                overviewQueryRepository.summarizeMonthlyAttendance(
                        tenantId, courseId, personId, monthStart, nextMonthStart, context, scope);

        String avatarUrl = faceImageUrlResolver.resolve(header.personId(), header.faceImagePath());

        return new StudentCourseOverviewDTO.Response(
                new StudentCourseOverviewDTO.StudentSummary(
                        header.personId(),
                        header.fullName(),
                        header.gender(),
                        header.personCode(),
                        header.currentBelt(),
                        header.personStatus(),
                        avatarUrl
                ),
                new StudentCourseOverviewDTO.CourseSummary(
                        header.courseId(),
                        header.courseName(),
                        header.courseLevel(),
                        header.courseStatus()
                ),
                asOfDate,
                mapActivePackages(packageRows),
                mapAttendanceStats(targetMonth.toString(), statsRow)
        );
    }

    static YearMonth resolveMonth(String month, LocalDate asOfDate) {
        if (month == null || month.isBlank()) {
            return YearMonth.from(asOfDate);
        }
        String trimmed = month.trim();
        if (!STRICT_YEAR_MONTH.matcher(trimmed).matches()) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER, "month must use YYYY-MM format");
        }
        try {
            return YearMonth.parse(trimmed);
        } catch (DateTimeParseException ex) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_PARAMETER, "month must use YYYY-MM format");
        }
    }

    static List<StudentCourseOverviewDTO.ActivePackage> mapActivePackages(List<ActivePackageScheduleRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, PackageAccumulator> byEnrollment = new LinkedHashMap<>();
        for (ActivePackageScheduleRow row : rows) {
            PackageAccumulator acc = byEnrollment.computeIfAbsent(
                    row.studentEnrollmentId(),
                    id -> new PackageAccumulator(row)
            );
            if (row.courseScheduleId() != null) {
                acc.schedules.add(new StudentCourseOverviewDTO.PackageSchedule(
                        row.courseScheduleId(),
                        row.branchId(),
                        row.branchName(),
                        row.branchAddress(),
                        row.weekday(),
                        row.startTime(),
                        row.endTime(),
                        row.sessionType(),
                        row.scheduleStatus(),
                        row.effectiveFrom(),
                        row.effectiveTo()
                ));
            }
        }
        return byEnrollment.values().stream()
                .map(PackageAccumulator::toDto)
                .toList();
    }

    static String derivePackageLabel(int durationMonths, int requiredSessionsPerWeek, int standardSessionsPerWeek) {
        int weeklySessions = standardSessionsPerWeek > 0 ? standardSessionsPerWeek : requiredSessionsPerWeek;
        if (weeklySessions > 0) {
            return "Gói " + durationMonths + " tháng · " + weeklySessions + " buổi/tuần";
        }
        return "Gói " + durationMonths + " tháng";
    }

    static StudentCourseOverviewDTO.AttendanceStats mapAttendanceStats(String month, MonthlyAttendanceStatsRow row) {
        if (row == null || row.totalRecords() == 0) {
            return StudentCourseOverviewDTO.AttendanceStats.empty(month);
        }
        long attended = row.presentCount() + row.makeupCount() + row.lateCount();
        double rate = ((double) attended / row.totalRecords()) * 100.0;
        return new StudentCourseOverviewDTO.AttendanceStats(
                month,
                row.totalRecords(),
                row.presentCount(),
                row.absentCount(),
                row.excusedCount(),
                row.makeupCount(),
                row.lateCount(),
                rate
        );
    }

    private static final class PackageAccumulator {
        private final ActivePackageScheduleRow header;
        private final List<StudentCourseOverviewDTO.PackageSchedule> schedules = new ArrayList<>();

        private PackageAccumulator(ActivePackageScheduleRow header) {
            this.header = header;
        }

        private StudentCourseOverviewDTO.ActivePackage toDto() {
            return new StudentCourseOverviewDTO.ActivePackage(
                    header.studentEnrollmentId(),
                    header.coursePurchaseId(),
                    header.trainingPlanId(),
                    derivePackageLabel(
                            header.durationMonths(),
                            header.requiredSessionsPerWeek(),
                            header.standardSessionsPerWeek()
                    ),
                    header.durationMonths(),
                    header.includedSessionCount(),
                    header.requiredSessionsPerWeek(),
                    header.standardSessionsPerWeek(),
                    header.status(),
                    header.startDate(),
                    header.endDate(),
                    List.copyOf(schedules)
            );
        }
    }
}
