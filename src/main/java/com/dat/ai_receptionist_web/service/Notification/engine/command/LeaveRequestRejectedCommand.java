package com.dat.ai_receptionist_web.service.Notification.engine.command;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record LeaveRequestRejectedCommand(
        UUID leaveRequestId,
        UUID personId,
        String studentName,
        UUID classSessionId,
        String leaveLabel,
        UUID makeupClassSessionId,
        String reviewNote,
        LeaveRequestPurpose purpose,
        LeaveRequestStatus status
) implements NotificationCommand {

    public static final String VARIANT_WITH_NOTE = "WITH_NOTE";
    public static final String VARIANT_WITHOUT_NOTE = "WITHOUT_NOTE";
    public static final String VARIANT_EARLY_LEAVE_WITH_NOTE = "EARLY_LEAVE_WITH_NOTE";
    public static final String VARIANT_EARLY_LEAVE_WITHOUT_NOTE = "EARLY_LEAVE_WITHOUT_NOTE";
    public static final String VARIANT_MAKEUP_WITH_NOTE = "MAKEUP_WITH_NOTE";
    public static final String VARIANT_MAKEUP_WITHOUT_NOTE = "MAKEUP_WITHOUT_NOTE";

    public static LeaveRequestRejectedCommand from(LeaveRequest request) {
        Objects.requireNonNull(request, "leaveRequest must not be null");
        Person person = Objects.requireNonNull(request.getPerson(), "leaveRequest.person must not be null");
        ClassSession leaveSession = Objects.requireNonNull(request.getClassSession(), "leaveRequest.classSession must not be null");
        String normalizedNote = request.getReviewNote() != null ? request.getReviewNote().trim() : "";
        return new LeaveRequestRejectedCommand(
                request.getLeaveRequestId(),
                person.getPersonId(),
                person.getFullName(),
                leaveSession.getClassSessionId(),
                NotificationFormatters.formatSession(leaveSession),
                request.getMakeupClassSession() != null ? request.getMakeupClassSession().getClassSessionId() : null,
                normalizedNote,
                request.getPurpose(),
                request.getStatus()
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.LEAVE_REQUEST_REJECTED;
    }

    @Override
    public String variant() {
        boolean hasNote = reviewNote != null && !reviewNote.isEmpty();
        if (purpose == LeaveRequestPurpose.EARLY_LEAVE) {
            return hasNote ? VARIANT_EARLY_LEAVE_WITH_NOTE : VARIANT_EARLY_LEAVE_WITHOUT_NOTE;
        }
        if (purpose == LeaveRequestPurpose.MAKEUP) {
            return hasNote ? VARIANT_MAKEUP_WITH_NOTE : VARIANT_MAKEUP_WITHOUT_NOTE;
        }
        return hasNote ? VARIANT_WITH_NOTE : VARIANT_WITHOUT_NOTE;
    }

    @Override
    public String referenceId() {
        return leaveRequestId.toString();
    }

    @Override
    public NotificationRecipients recipients() {
        return NotificationRecipients.person(personId);
    }

    @Override
    public Map<String, Object> variables() {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("leaveLabel", leaveLabel);
        vars.put("studentName", studentName);
        if (reviewNote != null && !reviewNote.isEmpty()) {
            vars.put("reviewNote", reviewNote);
        }
        return vars;
    }

    @Override
    public Map<String, Object> payloadFields() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("leaveRequestId", leaveRequestId);
        fields.put("personId", personId);
        fields.put("classSessionId", classSessionId);
        if (makeupClassSessionId != null) {
            fields.put("makeupClassSessionId", makeupClassSessionId);
        }
        if (purpose != null) {
            fields.put("purpose", purpose.name());
        }
        fields.put("status", status != null ? status.name() : null);
        return fields;
    }
}
