package com.dat.ai_receptionist_web.service.Notification.engine.command;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;

import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record AttendanceRecordedCommand(
        String variant,
        UUID personId,
        String studentName,
        UUID sessionAttendanceId,
        UUID classSessionId,
        String sessionDate,
        AttendanceStatus attendanceStatus
) implements NotificationCommand {

    public static AttendanceRecordedCommand from(SessionAttendance attendance) {
        return withVariant(NotificationTemplate.DEFAULT_VARIANT, attendance);
    }

    public static AttendanceRecordedCommand withVariant(String variant, SessionAttendance attendance) {
        Objects.requireNonNull(attendance, "attendance must not be null");
        Person person = Objects.requireNonNull(attendance.getPerson(), "attendance.person must not be null");
        return new AttendanceRecordedCommand(
                variant == null || variant.isBlank() ? NotificationTemplate.DEFAULT_VARIANT : variant,
                person.getPersonId(),
                person.getFullName(),
                attendance.getSessionAttendanceId(),
                attendance.getClassSession().getClassSessionId(),
                NotificationFormatters.formatDate(attendance.getClassSession().getSessionDate()),
                attendance.getAttendanceStatus()
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.ATTENDANCE_RECORDED;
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
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("studentName", studentName);
        vars.put("statusLabel", NotificationFormatters.attendanceLabel(attendanceStatus));
        if (sessionDate != null && !sessionDate.isEmpty()) {
            vars.put("sessionDate", sessionDate);
        }
        return vars;
    }

    @Override
    public Map<String, Object> payloadFields() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("personId", personId);
        fields.put("classSessionId", classSessionId);
        fields.put("attendanceStatus", attendanceStatus != null ? attendanceStatus.name() : null);
        fields.put("sessionAttendanceId", sessionAttendanceId);
        return fields;
    }
}
