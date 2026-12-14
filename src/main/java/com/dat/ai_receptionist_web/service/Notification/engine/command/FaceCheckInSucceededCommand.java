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

public record FaceCheckInSucceededCommand(
        String variant,
        UUID personId,
        String personName,
        UUID referenceEntityId,
        UUID classSessionId,
        AttendanceStatus attendanceStatus
) implements NotificationCommand {

    public static final String VARIANT_STUDENT = "STUDENT";
    public static final String VARIANT_COACH = "COACH";

    public static FaceCheckInSucceededCommand forStudent(SessionAttendance attendance) {
        Objects.requireNonNull(attendance, "attendance must not be null");
        Person person = Objects.requireNonNull(attendance.getPerson(), "attendance.person must not be null");
        return new FaceCheckInSucceededCommand(
                VARIANT_STUDENT,
                person.getPersonId(),
                person.getFullName(),
                attendance.getSessionAttendanceId(),
                attendance.getClassSession().getClassSessionId(),
                attendance.getAttendanceStatus()
        );
    }

    public static FaceCheckInSucceededCommand forCoach(Person coach, UUID classSessionId, UUID coachTimesheetId) {
        Objects.requireNonNull(coach, "coach must not be null");
        Objects.requireNonNull(classSessionId, "classSessionId must not be null");
        Objects.requireNonNull(coachTimesheetId, "coachTimesheetId must not be null");
        return new FaceCheckInSucceededCommand(
                VARIANT_COACH,
                coach.getPersonId(),
                coach.getFullName(),
                coachTimesheetId,
                classSessionId,
                null
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.FACE_CHECK_IN_SUCCEEDED;
    }

    @Override
    public String referenceId() {
        return referenceEntityId.toString();
    }

    @Override
    public NotificationRecipients recipients() {
        return NotificationRecipients.person(personId);
    }

    @Override
    public Map<String, Object> variables() {
        return Map.of("personName", personName);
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
