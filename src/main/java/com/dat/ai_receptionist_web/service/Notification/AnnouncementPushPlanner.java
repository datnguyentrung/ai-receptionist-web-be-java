package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Notification.UserNotificationPreference;
import com.dat.ai_receptionist_web.enums.Training.NotificationPreferenceGroup;
import com.dat.ai_receptionist_web.repository.Notification.UserNotificationPreferenceRepository;
import com.dat.ai_receptionist_web.repository.Security.AuthSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Seam duy nhất quyết định một tài khoản có thể nhận push announcement hay không:
 * thiết bị đang hoạt động (batch theo tập user) + notification preference nhóm ANNOUNCEMENT.
 * Inbox không phụ thuộc kết quả này.
 */
@Component
@RequiredArgsConstructor
public class AnnouncementPushPlanner {
    private static final int CHUNK = 1000;
    private static final NotificationPreferenceGroup GROUP = NotificationPreferenceGroup.ANNOUNCEMENT;

    private final AuthSessionRepository authSessionRepository;
    private final UserNotificationPreferenceRepository preferenceRepository;

    public record UserPush(Set<String> tokens, boolean pushEnabled) {
        public boolean eligible() {
            return pushEnabled && !tokens.isEmpty();
        }
    }

    public Map<UUID, UserPush> plan(UUID tenantId, Collection<UUID> userIds, LocalDateTime now) {
        return plan(tenantId, userIds, new HashSet<>(userIds), now);
    }

    public Map<UUID, UserPush> plan(UUID tenantId, Collection<UUID> userIds, Set<UUID> announcementUsers,
                                     LocalDateTime now) {
        List<UUID> all = new ArrayList<>(new LinkedHashSet<>(userIds));
        Map<UUID, Set<String>> tokens = new HashMap<>();
        Map<UUID, Boolean> pushEnabled = new HashMap<>();
        for (int i = 0; i < all.size(); i += CHUNK) {
            List<UUID> chunk = all.subList(i, Math.min(all.size(), i + CHUNK));
            for (Object[] row : authSessionRepository.findActiveFcmTokenRows(tenantId, chunk, now)) {
                tokens.computeIfAbsent((UUID) row[0], k -> new LinkedHashSet<>()).add((String) row[1]);
            }
            List<UUID> preferenceUsers = chunk.stream().filter(announcementUsers::contains).toList();
            if (!preferenceUsers.isEmpty()) {
                for (UserNotificationPreference pref : preferenceRepository.findAllByTenantAndGroupAndUsers(
                        tenantId, GROUP, preferenceUsers)) {
                    pushEnabled.put(pref.getUserId(), GROUP.isMandatory() || (pref.isEnabled() && pref.isPushEnabled()));
                }
            }
        }
        Map<UUID, UserPush> result = new LinkedHashMap<>();
        for (UUID userId : all) {
            result.put(userId, new UserPush(tokens.getOrDefault(userId, Set.of()),
                    pushEnabled.getOrDefault(userId, GROUP.isDefaultEnabled())));
        }
        return result;
    }
}
