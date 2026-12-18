package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AnnouncementActionLogRepository extends JpaRepository<AnnouncementActionLog, UUID> {
    Optional<AnnouncementActionLog> findByTenantIdAndNotificationIdAndActionAndClientRequestId(
            UUID tenantId, UUID notificationId, String action, UUID clientRequestId);
}
