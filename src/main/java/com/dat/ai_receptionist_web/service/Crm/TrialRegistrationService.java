package com.dat.ai_receptionist_web.service.Crm;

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
import lombok.RequiredArgsConstructor;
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
        return mapper.toResponse(repository.save(entity));
    }

    @Transactional
    public TrialRegistrationDTO.Response update(UUID id, TrialRegistrationDTO.UpdateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        TrialRegistration entity = findDetailed(id);
        mapper.updateEntity(request, entity);
        applyRelations(tenantId, entity, request.classSessionId(), request.coachPersonId());
        return mapper.toResponse(repository.save(entity));
    }

    @Transactional
    public void delete(UUID id) {
        repository.delete(findDetailed(id));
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
