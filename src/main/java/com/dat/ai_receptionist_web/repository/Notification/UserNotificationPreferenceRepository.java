package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.UserNotificationPreference;
import com.dat.ai_receptionist_web.enums.Training.NotificationPreferenceGroup;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserNotificationPreferenceRepository extends JpaRepository<UserNotificationPreference, UUID> {
    List<UserNotificationPreference> findAllByTenantIdAndUserId(UUID tenantId, UUID userId);

    Optional<UserNotificationPreference> findByTenantIdAndUserIdAndPreferenceGroup(
            UUID tenantId, UUID userId, NotificationPreferenceGroup preferenceGroup);

    @org.springframework.data.jpa.repository.Query("""
            select p from UserNotificationPreference p
            where p.tenantId = :tenantId and p.preferenceGroup = :group and p.userId in :userIds""")
    List<UserNotificationPreference> findAllByTenantAndGroupAndUsers(
            @org.springframework.data.repository.query.Param("tenantId") UUID tenantId,
            @org.springframework.data.repository.query.Param("group") NotificationPreferenceGroup group,
            @org.springframework.data.repository.query.Param("userIds") java.util.Collection<UUID> userIds);
}
