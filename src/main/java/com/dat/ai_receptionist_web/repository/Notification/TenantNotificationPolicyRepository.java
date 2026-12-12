package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.TenantNotificationPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantNotificationPolicyRepository extends JpaRepository<TenantNotificationPolicy, UUID> {
    List<TenantNotificationPolicy> findAllByTenantId(UUID tenantId);

    Optional<TenantNotificationPolicy> findByTenantIdAndNotificationKey(UUID tenantId, String notificationKey);

    void deleteByTenantIdAndNotificationKey(UUID tenantId, String notificationKey);
}
