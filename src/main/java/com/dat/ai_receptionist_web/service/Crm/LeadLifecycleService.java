package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.CrmErrorCode;
import com.dat.ai_receptionist_web.mapper.Crm.LeadMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Nguồn chân lý duy nhất cho vòng đời và chuyển trạng thái của Lead.
 * Mọi transition đều được kiểm tra, khóa bi quan theo tenant + leadId và ghi nhận timestamp phía server.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class LeadLifecycleService {
    private final LeadRepository leadRepository;
    private final TrialRegistrationRepository trialRegistrationRepository;
    private final PersonRepository personRepository;
    private final LeadMapper leadMapper;

    @Autowired(required = false)
    private NotificationScheduleCoordinator scheduleCoordinator;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional
    public LeadDTO.Response confirmContact(UUID leadId) {
        UUID tenantId = TenantContext.requireTenantId();
        Lead lead = lockLead(tenantId, leadId);
        if (lead.getStatus() == LeadStatus.LOST || lead.getStatus() == LeadStatus.CONVERTED) {
            throw new ApiException(CrmErrorCode.LEAD_INVALID_TRANSITION,
                    "Cannot confirm contact for a closed or converted lead");
        }
        lead.setLastContactedAt(LocalDateTime.now());
        if (lead.getStatus() == LeadStatus.NEW) {
            lead.setStatus(LeadStatus.CONTACTED);
        }
        Lead saved = save(lead);
        bumpLeadAndMarketing(tenantId);
        stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, saved.getLeadId());
        return leadMapper.toResponse(saved);
    }

    @Transactional
    public LeadDTO.Response markLost(UUID leadId) {
        UUID tenantId = TenantContext.requireTenantId();
        Lead lead = lockLead(tenantId, leadId);
        if (lead.getStatus() == LeadStatus.CONVERTED) {
            throw new ApiException(CrmErrorCode.LEAD_INVALID_TRANSITION,
                    "Cannot mark a converted lead as lost");
        }
        if (lead.getStatus() != LeadStatus.LOST) {
            lead.setStatus(LeadStatus.LOST);
            lead = save(lead);
            bumpLeadAndMarketing(tenantId);
        }
        stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, lead.getLeadId());
        stopReminder(NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE, lead.getLeadId());
        return leadMapper.toResponse(lead);
    }

    @Transactional
    public LeadDTO.Response reopen(UUID leadId) {
        UUID tenantId = TenantContext.requireTenantId();
        Lead lead = lockLead(tenantId, leadId);
        if (lead.getStatus() != LeadStatus.LOST) {
            throw new ApiException(CrmErrorCode.LEAD_INVALID_TRANSITION,
                    "Only lost leads can be reopened");
        }
        if (lead.getConvertedPerson() != null || lead.getConvertedAt() != null) {
            throw new ApiException(CrmErrorCode.LEAD_INVALID_TRANSITION,
                    "Converted lead cannot be reopened");
        }
        lead.setStatus(resolveCareStatus(tenantId, lead));
        Lead saved = save(lead);
        bumpLeadAndMarketing(tenantId);
        return leadMapper.toResponse(saved);
    }

    @Transactional
    public LeadDTO.Response convertToOfficial(UUID leadId, UUID convertedPersonId) {
        UUID tenantId = TenantContext.requireTenantId();
        Lead lead = lockLead(tenantId, leadId);
        if (lead.getStatus() == LeadStatus.LOST) {
            throw new ApiException(CrmErrorCode.LEAD_INVALID_TRANSITION,
                    "Cannot convert a lost lead; reopen it first");
        }
        if (convertedPersonId != null) {
            Person person = personRepository.findByTenantIdAndPersonId(tenantId, convertedPersonId)
                    .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
            lead.setConvertedPerson(person);
        }
        if (lead.getConvertedAt() == null) {
            lead.setConvertedAt(LocalDateTime.now());
        }
        lead.setStatus(LeadStatus.CONVERTED);
        Lead saved = save(lead);
        bumpLeadAndMarketing(tenantId);
        stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, saved.getLeadId());
        stopReminder(NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE, saved.getLeadId());
        return leadMapper.toResponse(saved);
    }

    /**
     * Đồng bộ trạng thái Lead trong cùng transaction sau khi tạo/cập nhật/xóa TrialRegistration.
     * Không bao giờ tự động thay đổi Lead đã CONVERTED hoặc LOST.
     */
    @Transactional
    public void syncFromTrialChange(UUID tenantId, UUID leadId) {
        if (tenantId == null) {
            log.warn("Skipping syncFromTrialChange and cache invalidation because tenantId is null (leadId={})", leadId);
            return;
        }
        if (leadId == null) {
            return;
        }
        Lead lead = lockLead(tenantId, leadId);
        if (lead.getStatus() == LeadStatus.CONVERTED || lead.getStatus() == LeadStatus.LOST) {
            return;
        }
        LeadStatus resolved = resolveCareStatus(tenantId, lead);
        if (lead.getStatus() != resolved) {
            lead.setStatus(resolved);
            save(lead);
            bumpLeadAndMarketing(tenantId);
        }
        if (resolved != LeadStatus.NEW) {
            stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, lead.getLeadId());
        }
    }

    private LeadStatus resolveCareStatus(UUID tenantId, Lead lead) {
        UUID leadId = lead.getLeadId();
        if (trialRegistrationRepository.existsByTenantIdAndLead_LeadIdAndStatus(
                tenantId, leadId, TrialRegistrationStatus.ATTENDED)) {
            return LeadStatus.TRIAL_ATTENDED;
        }
        if (trialRegistrationRepository.existsByTenantIdAndLead_LeadIdAndStatus(
                tenantId, leadId, TrialRegistrationStatus.BOOKED)) {
            return LeadStatus.TRIAL_BOOKED;
        }
        return lead.getLastContactedAt() != null ? LeadStatus.CONTACTED : LeadStatus.NEW;
    }

    private Lead lockLead(UUID tenantId, UUID leadId) {
        return leadRepository.findByTenantIdAndLeadIdForUpdate(tenantId, leadId)
                .orElseThrow(() -> new ApiException(CrmErrorCode.LEAD_NOT_FOUND));
    }

    private Lead save(Lead lead) {
        Lead saved = leadRepository.save(lead);
        return saved != null ? saved : lead;
    }

    private void stopReminder(NotificationEventCode code, UUID leadId) {
        if (scheduleCoordinator != null && leadId != null) {
            scheduleCoordinator.stopReminder(code, leadId);
        }
    }

    private void bumpLeadAndMarketing(UUID tenantId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.LEAD, CacheDomain.MARKETING);
        }
    }
}
