package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CachedLoader;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.CrmErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Crm.LeadMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.util.CacheKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class LeadService {
    private static final String REFERRERS_CACHE_NAME = "leadReferrers";
    private static final String[] REFERRERS_CACHE_FLAGS = {"analytics"};
    private final LeadRepository repository;
    private final TrialRegistrationRepository trialRegistrationRepository;
    private final TenantMembershipRepository memberships;
    private final PersonRepository personRepository;
    private final LeadMapper mapper;
    private final com.dat.ai_receptionist_web.service.Marketing.MarketingReferralEventService referrals;
    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator scheduleCoordinator;
    @Autowired(required = false)
    private CachedLoader cachedLoader;
    @Autowired(required = false)
    private TenantCacheEpoch cacheEpoch;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @Transactional(readOnly = true)
    public PageResponse<LeadDTO.SimpleResponse> list(LeadDTO.ListFilter filter, Pageable pageable) {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        return PageResponse.of(
                repository.findAll(
                        com.dat.ai_receptionist_web.repository.Crm.LeadSpecification.withFilter(tenantId, filter),
                        pageable
                ),
                mapper::toSimpleResponse
        );
    }

    @SuppressWarnings("unchecked")
    public PageResponse<LeadDTO.ReferrerOption> listReferrers(String search, Pageable pageable) {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        String normalizedSearch = search == null || search.isBlank() ? null : search.trim();
        if (cachedLoader == null) {
            return queryReferrers(tenantId, normalizedSearch, pageable);
        }
        String argsHash = CacheKeys.hash(normalizedSearch, CacheKeys.pageable(pageable));
        String baseKey = "tenant:%s:%s:referrers:%s".formatted(tenantId, CacheDomain.LEAD.key(), argsHash);
        java.util.function.Supplier<String> epochSupplier = cacheEpoch == null
                ? () -> TenantCacheEpoch.UNAVAILABLE_TOKEN
                : () -> cacheEpoch.compositeEpoch(tenantId, CacheDomain.LEAD);
        return cachedLoader.load(
                REFERRERS_CACHE_FLAGS,
                REFERRERS_CACHE_NAME,
                epochSupplier,
                baseKey,
                () -> queryReferrers(tenantId, normalizedSearch, pageable),
                PageResponse.class
        );
    }

    private PageResponse<LeadDTO.ReferrerOption> queryReferrers(UUID tenantId, String normalizedSearch, Pageable pageable) {
        if (transactionManager == null) {
            return executeQueryReferrers(tenantId, normalizedSearch, pageable);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        return tx.execute(status -> executeQueryReferrers(tenantId, normalizedSearch, pageable));
    }

    private PageResponse<LeadDTO.ReferrerOption> executeQueryReferrers(UUID tenantId, String normalizedSearch, Pageable pageable) {
        return PageResponse.of(
                memberships.findActiveReferrersInTenant(tenantId, normalizedSearch, pageable),
                tm -> {
                    User u = tm.getUser();
                    return new LeadDTO.ReferrerOption(u.getUserId(), u.getUserId().toString(), null);
                }
        );
    }

    @Transactional(readOnly = true)
    public LeadDTO.Response get(UUID id) {
        return mapper.toResponse(find(id));
    }

    @Transactional
    public LeadDTO.Response create(LeadDTO.CreateRequest request) {
        return create(request, com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP);
    }

    @Transactional
    public LeadDTO.Response createFromTbot(LeadDTO.TbotCreateRequest request) {
        return create(new LeadDTO.CreateRequest(request.fullName(),request.phoneNumber(),request.email(),request.birthDate(),
            com.dat.ai_receptionist_web.enums.Crm.LeadStatus.NEW,null,null,null,null,request.note(),null,null,
            null,null,request.acquisitionSource(),request.marketingContentId(),request.referralJourneyToken()),
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT);
    }

    private LeadDTO.Response create(LeadDTO.CreateRequest request, com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel channel) {
        Lead entity = new Lead();
        mapper.updateEntity(request, entity);
        entity.setStatus(com.dat.ai_receptionist_web.enums.Crm.LeadStatus.NEW);
        entity.setIntakeChannel(channel);
        applyRelations(entity, request.assignedUserId(), request.assignedPersonId(), request.convertedPersonId(), request.referredByPersonId());
        if(request.referralJourneyToken()!=null||request.referredByUserId()!=null||request.marketingContentId()!=null)
            referrals.prepareLead(entity,request.referralJourneyToken(),request.referredByUserId(),request.marketingContentId());
        // Serialize staff/TBot retries for the same contact + DOB. Never merge siblings by phone alone.
        UUID tenant = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        repository.acquireIntakeLock(LeadIdentity.lockKey(tenant, request.phoneNumber(), request.birthDate()));
        var existing = sameIdentity(tenant,request.fullName(),request.phoneNumber(),request.birthDate(),null);
        if(existing.isPresent()) {
            if(channel==com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP)
                throw new ApiException(CrmErrorCode.LEAD_DUPLICATE);
            return mapper.toResponse(existing.get());
        }
        repository.save(entity);
        repository.flush();
        if(request.referralJourneyToken()!=null)referrals.recordLead(entity,request.referralJourneyToken());
        bumpLeadAndMarketing(tenant);
        publishLeadCreated(entity);
        return mapper.toResponse(entity);
    }

    private void publishLeadCreated(Lead entity) {
        if (notificationEngine == null || entity.getLeadId() == null) {
            return;
        }
        NotificationRecipients recipients = entity.getAssignedUser() != null
                ? NotificationRecipients.user(entity.getAssignedUser().getUserId())
                : NotificationRecipients.permissions("LEAD_READ");
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.LEAD_CREATED,
                null,
                entity.getLeadId().toString(),
                "CR01:" + entity.getLeadId(),
                recipients,
                java.util.Map.of(),
                java.util.Map.of("leadId", entity.getLeadId()),
                null));
    }

    @Transactional
    public LeadDTO.Response update(UUID id, LeadDTO.UpdateRequest request) {
        Lead entity = find(id);
        UUID oldAssigneeId = entity.getAssignedUser() != null ? entity.getAssignedUser().getUserId() : null;
        UUID tenant = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        repository.acquireIntakeLock(LeadIdentity.lockKey(tenant,request.phoneNumber(),request.birthDate()));
        if(sameIdentity(tenant,request.fullName(),request.phoneNumber(),request.birthDate(),id).isPresent())
            throw new ApiException(CrmErrorCode.LEAD_DUPLICATE);
        mapper.updateEntity(request, entity);
        applyRelations(entity, request.assignedUserId(), request.assignedPersonId(), request.convertedPersonId(), request.referredByPersonId());
        if(request.marketingContentId()!=null)referrals.prepareLead(entity,null,null,request.marketingContentId());
        Lead saved = repository.save(entity);
        Lead effective = saved != null ? saved : entity;
        bumpLeadAndMarketing(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId());
        publishLeadAssignedIfChanged(effective, oldAssigneeId);
        if (scheduleCoordinator != null && (effective.getLastContactedAt() != null
                || effective.getStatus() == com.dat.ai_receptionist_web.enums.Crm.LeadStatus.CONVERTED
                || effective.getStatus() == com.dat.ai_receptionist_web.enums.Crm.LeadStatus.LOST)) {
            scheduleCoordinator.stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, effective.getLeadId());
            scheduleCoordinator.stopReminder(NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE, effective.getLeadId());
        }
        return mapper.toResponse(effective);
    }

    @Transactional
    public LeadDTO.Response assign(UUID id, UUID assignedUserId, UUID assignedPersonId) {
        Lead entity = find(id);
        UUID oldAssigneeId = entity.getAssignedUser() != null ? entity.getAssignedUser().getUserId() : null;
        entity.setAssignedUser(user(assignedUserId));
        entity.setAssignedPerson(person(assignedPersonId));
        Lead saved = repository.save(entity);
        Lead effective = saved != null ? saved : entity;
        bumpLeadAndMarketing(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId());
        publishLeadAssignedIfChanged(effective, oldAssigneeId);
        return mapper.toResponse(effective);
    }

    private void publishLeadAssignedIfChanged(Lead effective, UUID oldAssigneeId) {
        UUID newAssigneeId = effective.getAssignedUser() != null ? effective.getAssignedUser().getUserId() : null;
        if (notificationEngine != null && newAssigneeId != null && !newAssigneeId.equals(oldAssigneeId)) {
            notificationEngine.publish(new GenericNotificationCommand(
                    NotificationEventCode.LEAD_ASSIGNED,
                    null,
                    effective.getLeadId().toString(),
                    "CR02:" + effective.getLeadId() + ":" + newAssigneeId + ":" + System.currentTimeMillis(),
                    NotificationRecipients.user(newAssigneeId),
                    java.util.Map.of(),
                    java.util.Map.of("leadId", effective.getLeadId()),
                    null));
        }
    }

    private java.util.Optional<Lead> sameIdentity(UUID tenant,String name,String phone,java.time.LocalDate birthDate,UUID excluded) {
        if(LeadIdentity.phone(phone).isEmpty()) return java.util.Optional.empty();
        return repository.findByTenantIdAndBirthDateOrderByCreatedAtAscLeadIdAsc(tenant,birthDate).stream()
            .filter(lead -> !java.util.Objects.equals(lead.getLeadId(),excluded) || excluded==null)
            .filter(lead -> lead.getFullName()!=null && lead.getPhoneNumber()!=null)
            .filter(lead -> LeadIdentity.name(name).equals(LeadIdentity.name(lead.getFullName())) &&
                LeadIdentity.phone(phone).equals(LeadIdentity.phone(lead.getPhoneNumber())))
            .findFirst();
    }

    @Transactional
    public void delete(UUID id) {
        Lead entity = find(id);
        if (trialRegistrationRepository.existsByLead_LeadId(id)) {
            throw new ApiException(CrmErrorCode.LEAD_IN_USE);
        }
        repository.delete(entity);
        bumpLeadAndMarketing(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId());
    }

    private void bumpLeadAndMarketing(UUID tenantId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.LEAD, CacheDomain.MARKETING);
        }
    }

    private Lead find(UUID id) {
        return repository.findByTenantIdAndLeadId(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId(),id)
                .orElseThrow(() -> new ApiException(CrmErrorCode.LEAD_NOT_FOUND));
    }

    private void applyRelations(Lead entity, UUID assignedUserId, UUID assignedPersonId, UUID convertedPersonId, UUID referredByPersonId) {
        entity.setAssignedUser(user(assignedUserId));
        entity.setAssignedPerson(person(assignedPersonId));
        entity.setConvertedPerson(person(convertedPersonId));
        entity.setReferredByPerson(person(referredByPersonId));
    }

    private User user(UUID id) {
        if (id == null) {
            return null;
        }
        return memberships.findByTenantIdAndUser_UserId(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId(),id)
                .filter(m->m.getStatus()==com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE)
                .map(m->m.getUser()).filter(u->u.getStatus()==com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND));
    }

    private Person person(UUID id) {
        if (id == null) {
            return null;
        }
        return personRepository.findByTenantIdAndPersonId(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId(),id)
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
    }
}
