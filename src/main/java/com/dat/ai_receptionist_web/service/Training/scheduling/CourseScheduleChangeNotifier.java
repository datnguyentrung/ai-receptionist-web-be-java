package com.dat.ai_receptionist_web.service.Training.scheduling;

import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.ScheduleImpactType;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.command.CourseScheduleChangedCommand;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Nhận danh sách LeaveRequest bị ảnh hưởng (phát hiện trong transaction) và
 * phát sự kiện thông báo COURSE_SCHEDULE_CHANGED qua NotificationEngine sau commit.
 * Payload chỉ chứa ID nghiệp vụ và trạng thái đơn (không PII).
 */
@Component
@RequiredArgsConstructor
public class CourseScheduleChangeNotifier {
    private final NotificationEngine notificationEngine;

    public void notifyAfterCommit(UUID courseId, List<AffectedLeaveRequest> affected) {
        if (affected == null || affected.isEmpty()) {
            return;
        }
        notificationEngine.publish(CourseScheduleChangedCommand.of(courseId, affected));
    }

    public record AffectedLeaveRequest(
            UUID leaveRequestId,
            UUID personId,
            UUID courseId,
            UUID classSessionId,
            ScheduleImpactType impactType,
            LeaveRequestStatus requestStatus) {
    }
}
