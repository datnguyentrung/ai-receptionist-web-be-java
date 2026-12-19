package com.dat.ai_receptionist_web.enums.Notification;

/** Trạng thái push của một delivery unit (một tài khoản trong một announcement). */
public enum AnnouncementPushStatus {
    /**
     * Đang chờ worker lấy và gửi push.
     */
    PENDING,
    /**
     * Đang được worker xử lý gửi push.
     */
    PROCESSING,
    /**
     * Cổng gửi push (FCM) đã tiếp nhận yêu cầu thành công.
     */
    ACCEPTED,
    /**
     * Gửi push thất bại sau khi hết số lần thử lại hoặc gặp lỗi không thể phục hồi.
     */
    FAILED,
    /**
     * Bỏ qua gửi push (ví dụ: người dùng tắt push hoặc không có thiết bị hợp lệ).
     */
    SKIPPED,
    /** Recipient phụ của cùng tài khoản: push đã được gom vào recipient dẫn đầu. */
    COALESCED
}
