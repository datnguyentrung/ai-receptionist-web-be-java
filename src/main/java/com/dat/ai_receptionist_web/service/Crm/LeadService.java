package com.dat.ai_receptionist_web.service.Crm;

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
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LeadService {
    private final LeadRepository repository;
    private final TrialRegistrationRepository trialRegistrationRepository;
    private final TenantMembershipRepository memberships;
    private final PersonRepository personRepository;
    private final LeadMapper mapper;
    private final com.dat.ai_receptionist_web.service.Marketing.MarketingReferralEventService referrals;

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

    @Transactional(readOnly = true)
    public PageResponse<LeadDTO.ReferrerOption> listReferrers(String search, Pageable pageable) {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        String normalizedSearch = search == null || search.isBlank() ? null : search.trim();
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
            com.dat.ai_receptionist_web.enums.Crm.LeadStatus.NEW,null,null,null,request.note(),null,null,
            null,request.acquisitionSource(),request.marketingContentId(),request.referralJourneyToken()),
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT);
    }

    private LeadDTO.Response create(LeadDTO.CreateRequest request, com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel channel) {
        Lead entity = new Lead();
        mapper.updateEntity(request, entity);
        entity.setIntakeChannel(channel);
        applyRelations(entity, request.assignedUserId(), request.convertedPersonId(), request.referredByPersonId());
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
        return mapper.toResponse(entity);
    }

    @Transactional
    public LeadDTO.Response update(UUID id, LeadDTO.UpdateRequest request) {
        Lead entity = find(id);
        UUID tenant = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        repository.acquireIntakeLock(LeadIdentity.lockKey(tenant,request.phoneNumber(),request.birthDate()));
        if(sameIdentity(tenant,request.fullName(),request.phoneNumber(),request.birthDate(),id).isPresent())
            throw new ApiException(CrmErrorCode.LEAD_DUPLICATE);
        mapper.updateEntity(request, entity);
        applyRelations(entity, request.assignedUserId(), request.convertedPersonId(), request.referredByPersonId());
        if(request.marketingContentId()!=null)referrals.prepareLead(entity,null,null,request.marketingContentId());
        return mapper.toResponse(repository.save(entity));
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
    }

    private Lead find(UUID id) {
        return repository.findByTenantIdAndLeadId(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId(),id)
                .orElseThrow(() -> new ApiException(CrmErrorCode.LEAD_NOT_FOUND));
    }

    private void applyRelations(Lead entity, UUID assignedUserId, UUID convertedPersonId, UUID referredByPersonId) {
        entity.setAssignedUser(user(assignedUserId));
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
