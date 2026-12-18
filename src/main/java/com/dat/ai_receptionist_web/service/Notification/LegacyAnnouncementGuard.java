package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;

import java.util.Set;

/** Nhận diện dòng announcement để các endpoint legacy (notifications / notification-recipients) không đụng tới. */
final class LegacyAnnouncementGuard {
    static final Set<String> KEYS = Set.of("MANUAL_ANNOUNCEMENT", "URGENT_ANNOUNCEMENT");

    private LegacyAnnouncementGuard() {
    }

    static boolean isAnnouncement(Notification n) {
        return n != null && ((n.getNotificationKey() != null && KEYS.contains(n.getNotificationKey()))
                || n.getPublishStatus() != null || n.getAudienceSpec() != null);
    }

    static void rejectMutation(Notification n) {
        if (isAnnouncement(n)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED,
                    "Announcements cannot be modified through the legacy notification endpoints");
        }
    }
}
