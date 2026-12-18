package com.dat.ai_receptionist_web.repository.Core;

import com.dat.ai_receptionist_web.domain.Core.Tenant;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    Optional<Tenant> findByCode(String code);
    Optional<Tenant> findByPath(String path);
    boolean existsByCode(String code);
    boolean existsByPath(String path);
    boolean existsByPathAndTenantIdNot(String path, UUID tenantId);
    @org.springframework.data.jpa.repository.Query("""
            select t.tenantId from Tenant t where t.status = :status order by t.name
            """)
    List<UUID> findIdsByStatus(@org.springframework.data.repository.query.Param("status") TenantStatus status);
}
