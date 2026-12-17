package com.dat.ai_receptionist_web.enums.Notification;

/**
 * Trạng thái phát hành push của announcement. Inbox (in-app) luôn tồn tại ngay khi QUEUED;
 * FAILED/PARTIALLY_FAILED chỉ phản ánh việc đẩy push FCM, không ảnh hưởng inbox.
 */
public enum AnnouncementPublishStatus {
    QUEUED,
    PROCESSING,
    COMPLETED,
    PARTIALLY_FAILED,
    FAILED
}
