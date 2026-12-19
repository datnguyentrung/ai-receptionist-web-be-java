package com.dat.ai_receptionist_web.domain.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.enums.Core.BranchLocation;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Bản chụp thông tin lịch học tại thời điểm tạo buổi học.
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Embeddable
public class ClassSessionScheduleSnapshot {
    /**
     * Mã định danh lịch học gốc (có thể null nếu là buổi học phát sinh ngoài lịch).
     */
    @Column(name = "schedule_snapshot_id")
    private UUID scheduleId;

    /**
     * Mã định danh chi nhánh tổ chức buổi học.
     */
    @Column(name = "schedule_branch_id", nullable = false)
    private Long branchId;

    /**
     * Thứ trong tuần của buổi học theo lịch.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_weekday", nullable = false, length = 20)
    private Weekday weekday;

    /**
     * Cấp độ lớp học của buổi học.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_level", nullable = false, length = 20)
    private ScheduleLevel level;

    /**
     * Địa điểm chi nhánh nơi diễn ra buổi học.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_location", nullable = false, length = 50)
    private BranchLocation location;

    /**
     * Loại buổi học (thường hoặc đặc thù).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_session_type", nullable = false, length = 20)
    @Builder.Default
    private SessionType sessionType = SessionType.STANDARD;

    public ClassSessionScheduleSnapshot withSessionType(SessionType type) {
        return new ClassSessionScheduleSnapshot(scheduleId, branchId, weekday, level, location, type);
    }

    public static ClassSessionScheduleSnapshot from(CourseSchedule courseSchedule) {
        return ClassSessionScheduleSnapshot.builder()
                .scheduleId(courseSchedule.getCourseScheduleId())
                .branchId(courseSchedule.getBranch().getBranchId())
                .weekday(courseSchedule.getWeekday())
                .level(courseSchedule.getCourse().getLevel())
                .location(courseSchedule.getBranch().getBranchLocation())
                .sessionType(courseSchedule.getSessionType())
                .build();
    }

    public static ClassSessionScheduleSnapshot forAdHocSession(Course course, Branch branch, LocalDate sessionDate) {
        return ClassSessionScheduleSnapshot.builder()
                .scheduleId(null)
                .branchId(branch.getBranchId())
                .weekday(Weekday.fromJavaDayOfWeek(sessionDate.getDayOfWeek()))
                .level(course.getLevel())
                .location(branch.getBranchLocation())
                .sessionType(SessionType.STANDARD)
                .build();
    }
}
