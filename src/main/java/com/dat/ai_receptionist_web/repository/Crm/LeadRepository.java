package com.dat.ai_receptionist_web.repository.Crm;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface LeadRepository extends JpaRepository<Lead, UUID> {
    java.util.Optional<Lead> findByTenantIdAndLeadId(UUID tenantId, UUID leadId);
    org.springframework.data.domain.Page<Lead> findAllByTenantId(UUID tenantId,org.springframework.data.domain.Pageable pageable);
}
