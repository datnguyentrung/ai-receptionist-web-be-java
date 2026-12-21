package com.dat.ai_receptionist_web.repository.Crm;

import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface TrialRegistrationRepository extends JpaRepository<TrialRegistration, UUID>, JpaSpecificationExecutor<TrialRegistration> {
    @Override
    @EntityGraph(attributePaths = {
            "lead",
            "coachPerson",
            "classSession",
            "classSession.course",
            "classSession.courseSchedule"
    })
    Page<TrialRegistration> findAll(Specification<TrialRegistration> spec, Pageable pageable);

    @EntityGraph(attributePaths = {
            "lead",
            "coachPerson",
            "classSession",
            "classSession.course",
            "classSession.courseSchedule"
    })
    Optional<TrialRegistration> findByTenantIdAndTrialRegistrationId(UUID tenantId, UUID trialRegistrationId);

    boolean existsByLead_LeadId(UUID leadId);

    boolean existsByTenantIdAndLead_LeadIdAndStatus(
            UUID tenantId, UUID leadId, com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus status);

    boolean existsByClassSession_ClassSessionId(UUID classSessionId);

    @EntityGraph(attributePaths = {"lead", "coachPerson", "classSession", "classSession.course"})
    java.util.List<TrialRegistration> findByTenantIdAndStatusAndClassSession_SessionDate(
            UUID tenantId, com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus status, java.time.LocalDate sessionDate);

    @EntityGraph(attributePaths = {"lead", "coachPerson", "classSession", "classSession.course"})
    java.util.List<TrialRegistration> findByTenantIdAndStatusAndCoachFeedbackIsNull(
            UUID tenantId, com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus status);
}
