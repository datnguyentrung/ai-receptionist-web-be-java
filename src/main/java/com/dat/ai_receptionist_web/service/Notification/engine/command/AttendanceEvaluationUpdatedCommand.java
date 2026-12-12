package com.dat.ai_receptionist_web.service.Notification.engine.command;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record AttendanceEvaluationUpdatedCommand(
        UUID personId,
        String studentName,
        UUID sessionAttendanceId,
        UUID classSessionId,
        AttendanceStatus attendanceStatus
) implements NotificationCommand {

    public static AttendanceEvaluationUpdatedCommand from(SessionAttendance attendance) {
        Objects.requireNonNull(attendance, "attendance must not be null");
        Person person = Objects.requireNonNull(attendance.getPerson(), "attendance.person must not be null");
        return new AttendanceEvaluationUpdatedCommand(
                person.getPersonId(),
                person.getFullName(),
                attendance.getSessionAttendanceId(),
                attendance.getClassSession().getClassSessionId(),
                attendance.getAttendanceStatus()
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.ATTENDANCE_EVALUATION_UPDATED;
    }

    @Override
    public String referenceId() {
        return sessionAttendanceId.toString();
    }

    @Override
    public NotificationRecipients recipients() {
        return NotificationRecipients.person(personId);
    }

    @Override
    public Map<String, Object> variables() {
        return Map.of("studentName", studentName);
    }

    @Override
    public Map<String, Object> payloadFields() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("personId", personId);
        fields.put("classSessionId", classSessionId);
        if (attendanceStatus != null) {
            fields.put("attendanceStatus", attendanceStatus.name());
        }
        return fields;
    }
}
