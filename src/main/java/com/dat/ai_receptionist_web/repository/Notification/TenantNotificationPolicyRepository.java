package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.TenantNotificationPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantNotificationPolicyRepository extends JpaRepository<TenantNotificationPolicy, UUID> {
    String CACHE_NAME = "tenantNotificationPolicies";

    record PolicySnapshot(String notificationKey, boolean enabled, String paramsJson) {}

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    @org.springframework.cache.annotation.Cacheable(cacheNames = CACHE_NAME, key = "#p0.toString()")
    @org.springframework.data.jpa.repository.Query("""
            select new com.dat.ai_receptionist_web.repository.Notification.TenantNotificationPolicyRepository$PolicySnapshot(
                p.notificationKey, p.enabled, p.paramsJson)
            from TenantNotificationPolicy p where p.tenantId = :tenantId
            """)
    List<PolicySnapshot> findPolicySnapshots(@org.springframework.data.repository.query.Param("tenantId") UUID tenantId);

    Optional<TenantNotificationPolicy> findByTenantIdAndNotificationKey(UUID tenantId, String notificationKey);

    void deleteByTenantIdAndNotificationKey(UUID tenantId, String notificationKey);
}
