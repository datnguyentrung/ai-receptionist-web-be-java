package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Crm.TrialRegistrationDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.CrmErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Crm.TrialRegistrationMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationSpecification;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TrialRegistrationService {
    private final TrialRegistrationRepository repository;
    private final LeadRepository leadRepository;
    private final ClassSessionRepository classSessionRepository;
    private final PersonRepository personRepository;
    private final TrialRegistrationMapper mapper;
    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator scheduleCoordinator;
    @Autowired(required = false)
    private LeadLifecycleService leadLifecycleService;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public PageResponse<TrialRegistrationDTO.SimpleResponse> list(
            TrialRegistrationDTO.ListFilter filter,
            Pageable pageable
    ) {
        UUID tenantId = TenantContext.requireTenantId();
        return PageResponse.of(
                repository.findAll(TrialRegistrationSpecification.withFilter(tenantId, filter), pageable),
                mapper::toSimpleResponse
        );
    }

    @Transactional(readOnly = true)
    public TrialRegistrationDTO.Response get(UUID id) {
        return mapper.toResponse(findDetailed(id));
    }

    @Transactional
    public TrialRegistrationDTO.Response create(TrialRegistrationDTO.CreateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        TrialRegistration entity = new TrialRegistration();
        mapper.updateEntity(request, entity);
        entity.setLead(lead(tenantId, request.leadId()));
        applyRelations(tenantId, entity, request.classSessionId(), request.coachPersonId());
        TrialRegistration saved = repository.save(entity);
        repository.flush();
        if (leadLifecycleService != null && saved.getLead() != null) {
            leadLifecycleService.syncFromTrialChange(tenantId, saved.getLead().getLeadId());
        }
        bumpLeadAndMarketing(tenantId);
        if (notificationEngine != null
                && saved.getStatus() == com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus.BOOKED
                && saved.getCoachPerson() != null
                && saved.getClassSession() != null) {
            String courseName = saved.getClassSession().getCourse() != null
                    ? saved.getClassSession().getCourse().getName() : "Khóa học";
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.TRIAL_REGISTRATION_CREATED,
                    null,
                    saved.getTrialRegistrationId().toString(),
                    "CR06:" + saved.getTrialRegistrationId(),
                    NotificationRecipients.person(saved.getCoachPerson().getPersonId()),
                    java.util.Map.of(
                            "courseName", courseName,
                            "trialTimeLabel", NotificationFormatters.formatSession(saved.getClassSession())),
                    java.util.Map.of(
                            "trialRegistrationId", saved.getTrialRegistrationId(),
                            "leadId", saved.getLead().getLeadId(),
                            "classSessionId", saved.getClassSession().getClassSessionId()),
                    null));
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public TrialRegistrationDTO.Response update(UUID id, TrialRegistrationDTO.UpdateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        TrialRegistration entity = findDetailed(id);
        var oldStatus = entity.getStatus();
        ClassSession oldSession = entity.getClassSession();
        UUID oldSessionId = oldSession != null ? oldSession.getClassSessionId() : null;
        String oldTimeLabel = oldSession != null ? NotificationFormatters.formatSession(oldSession) : "";
        mapper.updateEntity(request, entity);
        applyRelations(tenantId, entity, request.classSessionId(), request.coachPersonId());
        TrialRegistration saved = repository.save(entity);
        repository.flush();
        if (leadLifecycleService != null && saved.getLead() != null) {
            leadLifecycleService.syncFromTrialChange(tenantId, saved.getLead().getLeadId());
        }
        bumpLeadAndMarketing(tenantId);
        publishTrialUpdateNotifications(saved, oldStatus, oldSessionId, oldTimeLabel);
        if (scheduleCoordinator != null && saved.getCoachFeedback() != null && !saved.getCoachFeedback().isBlank()) {
            scheduleCoordinator.stopReminder(NotificationEventCode.TRIAL_FEEDBACK_REQUIRED, saved.getTrialRegistrationId());
        }
        return mapper.toResponse(saved);
    }

    private void publishTrialUpdateNotifications(
            TrialRegistration saved,
            com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus oldStatus,
            UUID oldSessionId,
            String oldTimeLabel) {
        if (notificationEngine == null || saved.getClassSession() == null || saved.getLead() == null) {
            return;
        }
        NotificationRecipients crmRecipients = saved.getLead().getAssignedUser() != null
                ? NotificationRecipients.user(saved.getLead().getAssignedUser().getUserId())
                : NotificationRecipients.permissions("TRIAL_REGISTRATION_READ");
        String courseName = saved.getClassSession().getCourse() != null
                ? saved.getClassSession().getCourse().getName() : "Khóa học";

        if (saved.getStatus() != oldStatus
                && (saved.getStatus() == com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus.ATTENDED
                || saved.getStatus() == com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus.NO_SHOW)) {
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.TRIAL_REGISTRATION_OUTCOME,
                    saved.getStatus().name(),
                    saved.getTrialRegistrationId().toString(),
                    "CR08:" + saved.getTrialRegistrationId() + ":" + saved.getStatus().name(),
                    crmRecipients,
                    java.util.Map.of("courseName", courseName),
                    java.util.Map.of(
                            "trialRegistrationId", saved.getTrialRegistrationId(),
                            "leadId", saved.getLead().getLeadId(),
                            "classSessionId", saved.getClassSession().getClassSessionId(),
                            "trialStatus", saved.getStatus().name()),
                    null));
        } else if (saved.getStatus() != oldStatus
                && saved.getStatus() == com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus.CANCELLED) {
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.TRIAL_REGISTRATION_CHANGED,
                    "CANCELLED",
                    saved.getTrialRegistrationId().toString(),
                    "CR10:" + saved.getTrialRegistrationId() + ":CANCELLED",
                    crmRecipients,
                    java.util.Map.of("trialTimeLabel", oldTimeLabel),
                    java.util.Map.of(
                            "trialRegistrationId", saved.getTrialRegistrationId(),
                            "leadId", saved.getLead().getLeadId(),
                            "classSessionId", saved.getClassSession().getClassSessionId()),
                    null));
        } else if (saved.getClassSession() != null
                && oldSessionId != null
                && !oldSessionId.equals(saved.getClassSession().getClassSessionId())) {
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("trialRegistrationId", saved.getTrialRegistrationId());
            payload.put("leadId", saved.getLead().getLeadId());
            payload.put("classSessionId", saved.getClassSession().getClassSessionId());
            payload.put("previousClassSessionId", oldSessionId);
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.TRIAL_REGISTRATION_CHANGED,
                    "RESCHEDULED",
                    saved.getTrialRegistrationId().toString(),
                    "CR10:" + saved.getTrialRegistrationId() + ":RESCHEDULED:" + saved.getClassSession().getClassSessionId(),
                    crmRecipients,
                    java.util.Map.of(
                            "oldTrialTimeLabel", oldTimeLabel,
                            "newTrialTimeLabel", NotificationFormatters.formatSession(saved.getClassSession())),
                    payload,
                    null));
        }
    }

    @Transactional
    public void delete(UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        TrialRegistration existing = findDetailed(id);
        UUID leadId = existing.getLead() != null ? existing.getLead().getLeadId() : null;
        repository.delete(existing);
        repository.flush();
        if (leadLifecycleService != null && leadId != null) {
            leadLifecycleService.syncFromTrialChange(tenantId, leadId);
        }
        bumpLeadAndMarketing(tenantId);
    }

    private void bumpLeadAndMarketing(UUID tenantId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.LEAD, CacheDomain.MARKETING);
        }
    }

    private TrialRegistration findDetailed(UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        return repository.findByTenantIdAndTrialRegistrationId(tenantId, id)
                .orElseThrow(() -> new ApiException(CrmErrorCode.TRIAL_REGISTRATION_NOT_FOUND));
    }

    private Lead lead(UUID tenantId, UUID id) {
        return leadRepository.findByTenantIdAndLeadId(tenantId, id)
                .orElseThrow(() -> new ApiException(CrmErrorCode.LEAD_NOT_FOUND));
    }

    private void applyRelations(
            UUID tenantId,
            TrialRegistration entity,
            UUID classSessionId,
            UUID coachPersonId
    ) {
        entity.setClassSession(classSession(tenantId, classSessionId));
        entity.setCoachPerson(person(tenantId, coachPersonId));
    }

    private ClassSession classSession(UUID tenantId, UUID id) {
        if (id == null) {
            return null;
        }
        ClassSession session = classSessionRepository.findDetailedById(id)
                .filter(s -> tenantId.equals(s.getTenantId()))
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        if (session.getStatus() == SessionStatus.CANCELLED) {
            throw new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND);
        }
        return session;
    }

    private Person person(UUID tenantId, UUID id) {
        if (id == null) {
            return null;
        }
        return personRepository.findByTenantIdAndPersonId(tenantId, id)
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
    }
}
