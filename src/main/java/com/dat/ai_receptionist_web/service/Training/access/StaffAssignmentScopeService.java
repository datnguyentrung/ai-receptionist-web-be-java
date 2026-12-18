package com.dat.ai_receptionist_web.service.Training.access;

import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.repository.Training.StaffAssignmentScopeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Nguồn sự thật DUY NHẤT cho câu hỏi "nhân sự (person) này được phân công vào lịch/buổi/học viên nào".
 * Không nhìn role, không nhìn permission: chỉ dữ liệu phân công (CourseStaffAssignment) và ghi danh.
 * Bộ trạng thái phân công theo {@link Mode}: gửi thông báo chỉ tính ACTIVE; xem lịch sử tính ACTIVE + ENDED.
 * Attendance / ClassSession policy hiện có KHÔNG đổi (sẽ migrate sau).
 */
@Service
@RequiredArgsConstructor
public class StaffAssignmentScopeService {
    public enum Mode {
        /** Quyền hành động hiện tại (gửi): chỉ phân công ACTIVE còn hiệu lực tại ngày xét. */
        SEND(Set.of(CourseStaffAssignmentStatus.ACTIVE), false),
        /** Quyền xem lịch sử: ACTIVE + ENDED (từng thực sự hiệu lực), lịch cấp độ schedule bỏ ràng buộc endDate. */
        HISTORY(Set.of(CourseStaffAssignmentStatus.ACTIVE, CourseStaffAssignmentStatus.ENDED), true);

        private final Set<CourseStaffAssignmentStatus> statuses;
        private final boolean ignoreEndDate;

        Mode(Set<CourseStaffAssignmentStatus> statuses, boolean ignoreEndDate) {
            this.statuses = statuses;
            this.ignoreEndDate = ignoreEndDate;
        }

        public Set<CourseStaffAssignmentStatus> statuses() {
            return statuses;
        }
    }

    private final StaffAssignmentScopeRepository repository;

    /** Các CourseSchedule nhân sự được phân công tại ngày {@code on}. */
    public Set<UUID> assignedCourseScheduleIds(UUID staffPersonId, LocalDate on, Mode mode) {
        if (staffPersonId == null) return Set.of();
        return repository.assignedCourseScheduleIds(staffPersonId, on, mode.statuses, mode.ignoreEndDate);
    }

    public boolean isAssignedToSchedule(UUID staffPersonId, UUID courseScheduleId, LocalDate on, Mode mode) {
        return courseScheduleId != null && assignedCourseScheduleIds(staffPersonId, on, mode).contains(courseScheduleId);
    }

    /** Các buổi học (trong {@code sessionIds}) mà nhân sự được phân công vào đúng lịch của buổi tại ngày buổi học. */
    public Set<UUID> assignedSessionIds(UUID staffPersonId, Collection<UUID> sessionIds, Mode mode) {
        if (staffPersonId == null || sessionIds == null || sessionIds.isEmpty()) return Set.of();
        return repository.assignedSessionIds(staffPersonId, sessionIds, mode.statuses);
    }

    /** Trong {@code personIds}, những học viên đang học một trong {@code courseScheduleIds}. */
    public Set<UUID> studentsEnrolledInSchedules(Collection<UUID> courseScheduleIds, Collection<UUID> personIds, LocalDate on) {
        if (courseScheduleIds == null || courseScheduleIds.isEmpty() || personIds == null || personIds.isEmpty()) return Set.of();
        return repository.studentPersonIdsInSchedules(courseScheduleIds, personIds, on);
    }
}
