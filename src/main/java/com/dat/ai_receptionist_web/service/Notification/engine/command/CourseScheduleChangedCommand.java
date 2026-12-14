package com.dat.ai_receptionist_web.service.Notification.engine.command;

import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseScheduleChangeNotifier.AffectedLeaveRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record CourseScheduleChangedCommand(
        UUID courseId,
        List<Map<String, Object>> affectedPayloads
) implements NotificationCommand {

    private static final String SYSTEM_ADMIN_ROLE = "SYSTEM_ADMIN";

    public static CourseScheduleChangedCommand of(UUID courseId, List<AffectedLeaveRequest> affected) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(affected, "affected must not be null");
        List<Map<String, Object>> items = affected.stream()
                .map(CourseScheduleChangedCommand::toPayloadItem)
                .toList();
        return new CourseScheduleChangedCommand(courseId, items);
    }

    private static Map<String, Object> toPayloadItem(AffectedLeaveRequest item) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("leaveRequestId", item.leaveRequestId());
        values.put("personId", item.personId());
        values.put("courseId", item.courseId());
        values.put("classSessionId", item.classSessionId());
        values.put("impactType", item.impactType().name());
        values.put("requestStatus", item.requestStatus().name());
        return values;
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.COURSE_SCHEDULE_CHANGED;
    }

    @Override
    public String referenceId() {
        return courseId.toString();
    }

    @Override
    public NotificationRecipients recipients() {
        return NotificationRecipients.roles(SYSTEM_ADMIN_ROLE);
    }

    @Override
    public List<?> arrayPayload() {
        return affectedPayloads;
    }
}
