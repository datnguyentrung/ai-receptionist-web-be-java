package com.dat.ai_receptionist_web.repository.Crm;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface LeadRepository extends JpaRepository<Lead, UUID>, JpaSpecificationExecutor<Lead> {
    @org.springframework.data.jpa.repository.Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))", nativeQuery = true)
    void acquireIntakeLock(@org.springframework.data.repository.query.Param("lockKey") String lockKey);

    java.util.List<Lead> findByTenantIdAndBirthDateOrderByCreatedAtAscLeadIdAsc(UUID tenantId, java.time.LocalDate birthDate);
    java.util.Optional<Lead> findByTenantIdAndLeadId(UUID tenantId, UUID leadId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT l FROM Lead l WHERE l.tenantId = :tenantId AND l.leadId = :leadId")
    java.util.Optional<Lead> findByTenantIdAndLeadIdForUpdate(
            @org.springframework.data.repository.query.Param("tenantId") UUID tenantId,
            @org.springframework.data.repository.query.Param("leadId") UUID leadId);
    org.springframework.data.domain.Page<Lead> findAllByTenantId(UUID tenantId,org.springframework.data.domain.Pageable pageable);

    java.util.List<Lead> findByTenantIdAndStatusAndLastContactedAtIsNullAndCreatedAtBefore(
            UUID tenantId, com.dat.ai_receptionist_web.enums.Crm.LeadStatus status, java.time.LocalDateTime cutoff);

    java.util.List<Lead> findByTenantIdAndStatusInAndNextFollowUpAtIsNotNull(
            UUID tenantId, java.util.Collection<com.dat.ai_receptionist_web.enums.Crm.LeadStatus> statuses);

    java.util.Optional<Lead> findFirstByTenantIdAndConvertedPerson_PersonId(UUID tenantId, UUID personId);
}
