package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Component
@RequiredArgsConstructor
public class CrmNotificationScheduler {
    private static final List<LeadStatus> ACTIVE_FOLLOW_UP_STATUSES = List.of(
            LeadStatus.NEW, LeadStatus.CONTACTED, LeadStatus.TRIAL_BOOKED, LeadStatus.TRIAL_ATTENDED);

    private final TenantJobRunner tenantJobRunner;
    private final NotificationScheduleCoordinator coordinator;
    private final LeadRepository leadRepository;
    private final TrialRegistrationRepository trialRepository;

    @Scheduled(cron = "${app.background.crm-reminders-cron:0 */5 * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runCrmReminders() {
        tenantJobRunner.runForAllActiveTenants("crm-notification-5m", this::processTenant);
    }

    void processTenant(UUID tenantId) {
        LocalDateTime now = coordinator.now();
        LocalDate today = now.toLocalDate();

        // CR03: First contact overdue
        int firstContactOverdueMin = coordinator.getIntParam(tenantId, NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, "overdueMinutes", 30);
        int firstContactRepeatMin = coordinator.getIntParam(tenantId, NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, "repeatMinutes", 60);
        List<Lead> uncontactedLeads = leadRepository.findByTenantIdAndStatusAndLastContactedAtIsNullAndCreatedAtBefore(
                tenantId, LeadStatus.NEW, now.minusMinutes(firstContactOverdueMin));
        for (Lead lead : uncontactedLeads) {
            long overdueMin = Math.max(firstContactOverdueMin, Duration.between(lead.getCreatedAt(), now).toMinutes());
            String variant = lead.getAssignedUser() != null ? null : "QUEUE";
            NotificationRecipients recipients = lead.getAssignedUser() != null
                    ? NotificationRecipients.user(lead.getAssignedUser().getUserId())
                    : NotificationRecipients.permissions("LEAD_READ");
            coordinator.fireRepeated(
                    NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE,
                    lead.getLeadId(),
                    Duration.ofMinutes(firstContactRepeatMin),
                    () -> new GenericNotificationCommand(
                            NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE,
                            variant,
                            lead.getLeadId().toString(),
                            null,
                            recipients,
                            Map.of("overdueMinutes", overdueMin),
                            Map.of("leadId", lead.getLeadId()),
                            null));
        }

        // CR04 & CR05: Follow-up due and overdue
        int managerOverdueMin = coordinator.getIntParam(tenantId, NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE, "managerOverdueMinutes", 120);
        List<Lead> followUpLeads = leadRepository.findByTenantIdAndStatusInAndNextFollowUpAtIsNotNull(
                tenantId, ACTIVE_FOLLOW_UP_STATUSES);
        for (Lead lead : followUpLeads) {
            if (lead.getAssignedUser() == null || lead.getNextFollowUpAt() == null) continue;
            LocalDateTime due = lead.getNextFollowUpAt();
            String followUpLabel = NotificationFormatters.formatDateTime(due);
            if (!now.isBefore(due) && now.isBefore(due.plusMinutes(15))) {
                UUID occId = UUID.nameUUIDFromBytes(("CR04:" + lead.getLeadId() + ":" + due).getBytes());
                coordinator.fireOnce(NotificationEventCode.LEAD_FOLLOW_UP_DUE, occId, () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.LEAD_FOLLOW_UP_DUE,
                                null,
                                lead.getLeadId().toString(),
                                "CR04:" + lead.getLeadId() + ":" + due,
                                NotificationRecipients.user(lead.getAssignedUser().getUserId()),
                                Map.of("followUpTimeLabel", followUpLabel),
                                Map.of("leadId", lead.getLeadId(), "nextFollowUpAt", due.toString()),
                                null));
            }
            if (now.isAfter(due.plusMinutes(15))) {
                coordinator.fireRepeated(
                        NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE,
                        lead.getLeadId(),
                        Duration.ofMinutes(60),
                        () -> new GenericNotificationCommand(
                                NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE,
                                "ASSIGNEE",
                                lead.getLeadId().toString(),
                                null,
                                NotificationRecipients.user(lead.getAssignedUser().getUserId()),
                                Map.of("followUpTimeLabel", followUpLabel),
                                Map.of("leadId", lead.getLeadId(), "nextFollowUpAt", due.toString()),
                                null));
                long overdueMinutes = Duration.between(due, now).toMinutes();
                if (overdueMinutes >= managerOverdueMin) {
                    UUID mgrKey = UUID.nameUUIDFromBytes(("CR05_MGR:" + lead.getLeadId()).getBytes());
                    coordinator.fireRepeated(
                            NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE,
                            mgrKey,
                            Duration.ofMinutes(120),
                            () -> new GenericNotificationCommand(
                                    NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE,
                                    "MANAGER",
                                    lead.getLeadId().toString(),
                                    null,
                                    NotificationRecipients.permissions("LEAD_READ"),
                                    Map.of("overdueMinutes", overdueMinutes),
                                    Map.of("leadId", lead.getLeadId(), "nextFollowUpAt", due.toString()),
                                    null));
                }
            }
        }

        // CR07: Trial session starting soon (30m before)
        int trialBeforeMin = coordinator.getIntParam(tenantId, NotificationEventCode.TRIAL_SESSION_STARTING_SOON, "beforeMinutes", 30);
        for (TrialRegistration trial : trialRepository.findByTenantIdAndStatusAndClassSession_SessionDate(
                tenantId, TrialRegistrationStatus.BOOKED, today)) {
            if (trial.getCoachPerson() == null || trial.getClassSession() == null || trial.getClassSession().getStartTime() == null) {
                continue;
            }
            LocalDateTime startAt = LocalDateTime.of(trial.getClassSession().getSessionDate(), trial.getClassSession().getStartTime());
            if (!now.isBefore(startAt.minusMinutes(trialBeforeMin)) && now.isBefore(startAt)) {
                String courseName = trial.getClassSession().getCourse() != null
                        ? trial.getClassSession().getCourse().getName() : "Khóa học";
                coordinator.fireOnce(NotificationEventCode.TRIAL_SESSION_STARTING_SOON, trial.getTrialRegistrationId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.TRIAL_SESSION_STARTING_SOON,
                                null,
                                trial.getTrialRegistrationId().toString(),
                                "CR07:" + trial.getTrialRegistrationId(),
                                NotificationRecipients.person(trial.getCoachPerson().getPersonId()),
                                Map.of(
                                        "courseName", courseName,
                                        "startTime", trial.getClassSession().getStartTime().toString()),
                                Map.of(
                                        "trialRegistrationId", trial.getTrialRegistrationId(),
                                        "leadId", trial.getLead().getLeadId(),
                                        "classSessionId", trial.getClassSession().getClassSessionId()),
                                null));
            }
        }

        // CR09: Trial feedback required (30m after session end, repeat 120m)
        for (TrialRegistration attended : trialRepository.findByTenantIdAndStatusAndCoachFeedbackIsNull(
                tenantId, TrialRegistrationStatus.ATTENDED)) {
            if (attended.getCoachPerson() == null || attended.getClassSession() == null
                    || attended.getClassSession().getEndTime() == null) {
                continue;
            }
            LocalDateTime endAt = LocalDateTime.of(attended.getClassSession().getSessionDate(), attended.getClassSession().getEndTime());
            if (!now.isBefore(endAt.plusMinutes(30))) {
                String courseName = attended.getClassSession().getCourse() != null
                        ? attended.getClassSession().getCourse().getName() : "Khóa học";
                coordinator.fireRepeated(
                        NotificationEventCode.TRIAL_FEEDBACK_REQUIRED,
                        attended.getTrialRegistrationId(),
                        Duration.ofMinutes(120),
                        () -> new GenericNotificationCommand(
                                NotificationEventCode.TRIAL_FEEDBACK_REQUIRED,
                                null,
                                attended.getTrialRegistrationId().toString(),
                                null,
                                NotificationRecipients.person(attended.getCoachPerson().getPersonId()),
                                Map.of("courseName", courseName),
                                Map.of(
                                        "trialRegistrationId", attended.getTrialRegistrationId(),
                                        "leadId", attended.getLead().getLeadId(),
                                        "classSessionId", attended.getClassSession().getClassSessionId()),
                                null));
            }
        }
    }
}
