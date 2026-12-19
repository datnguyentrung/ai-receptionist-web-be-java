package com.dat.ai_receptionist_web.enums.Notification;

/**
 * Trạng thái phát hành push của announcement. Inbox (in-app) luôn tồn tại ngay khi QUEUED;
 * FAILED/PARTIALLY_FAILED chỉ phản ánh việc đẩy push FCM, không ảnh hưởng inbox.
 */
public enum AnnouncementPublishStatus {
    /**
     * Đang nằm trong hàng đợi chờ worker xử lý phát hành push.
     */
    QUEUED,
    /**
     * Worker đang xử lý gửi push đến các người nhận.
     */
    PROCESSING,
    /**
     * Đã hoàn tất gửi push cho toàn bộ người nhận hợp lệ.
     */
    COMPLETED,
    /**
     * Hoàn tất nhưng có một phần người nhận gửi push thất bại.
     */
    PARTIALLY_FAILED,
    /**
     * Quá trình phát hành push thất bại hoàn toàn.
     */
    FAILED
}
