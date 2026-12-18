package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface NotificationReminderStateRepository extends JpaRepository<NotificationReminderState, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<NotificationReminderState> findByTenantIdAndNotificationKeyAndBusinessEntityId(
            UUID tenantId, String notificationKey, UUID businessEntityId);
}
