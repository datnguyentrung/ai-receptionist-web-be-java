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

public record LeaveRequestApprovedCommand(
        UUID leaveRequestId,
        UUID personId,
        String studentName,
        UUID classSessionId,
        String leaveLabel,
        UUID makeupClassSessionId,
        String makeupLabel,
        LeaveRequestPurpose purpose,
        boolean forfeited,
        LeaveRequestStatus status
) implements NotificationCommand {

    public static final String VARIANT_WITH_MAKEUP = "WITH_MAKEUP";
    public static final String VARIANT_WITHOUT_MAKEUP = "WITHOUT_MAKEUP";
    public static final String VARIANT_WITH_FORFEIT = "WITH_FORFEIT";
    public static final String VARIANT_EARLY_LEAVE = "EARLY_LEAVE";
    public static final String VARIANT_MAKEUP = "MAKEUP";

    public static LeaveRequestApprovedCommand from(LeaveRequest request) {
        return from(request, false);
    }

    public static LeaveRequestApprovedCommand from(LeaveRequest request, boolean forfeited) {
        Objects.requireNonNull(request, "leaveRequest must not be null");
        Person person = Objects.requireNonNull(request.getPerson(), "leaveRequest.person must not be null");
        ClassSession leaveSession = Objects.requireNonNull(request.getClassSession(), "leaveRequest.classSession must not be null");
        ClassSession makeupSession = request.getMakeupClassSession();
        return new LeaveRequestApprovedCommand(
                request.getLeaveRequestId(),
                person.getPersonId(),
                person.getFullName(),
                leaveSession.getClassSessionId(),
                NotificationFormatters.formatSession(leaveSession),
                makeupSession != null ? makeupSession.getClassSessionId() : null,
                makeupSession != null ? NotificationFormatters.formatSession(makeupSession) : null,
                request.getPurpose(),
                forfeited,
                request.getStatus()
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.LEAVE_REQUEST_APPROVED;
    }

    @Override
    public String variant() {
        if (purpose == LeaveRequestPurpose.EARLY_LEAVE) {
            return VARIANT_EARLY_LEAVE;
        }
        if (purpose == LeaveRequestPurpose.MAKEUP) {
            return VARIANT_MAKEUP;
        }
        if (makeupClassSessionId != null) {
            return VARIANT_WITH_MAKEUP;
        }
        return forfeited ? VARIANT_WITH_FORFEIT : VARIANT_WITHOUT_MAKEUP;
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
        if (makeupLabel != null) {
            vars.put("makeupLabel", makeupLabel);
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
