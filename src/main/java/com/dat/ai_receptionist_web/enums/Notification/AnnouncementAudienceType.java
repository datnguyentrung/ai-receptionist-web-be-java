package com.dat.ai_receptionist_web.enums.Notification;

/**
 * Nhóm đối tượng nhận thông báo chủ động (announcement).
 */
public enum AnnouncementAudienceType {
    /**
     * Học viên thuộc phạm vi mục tiêu.
     */
    STUDENT,
    /**
     * Phụ huynh hoặc người giám hộ của học viên thuộc phạm vi mục tiêu.
     */
    GUARDIAN,
    /**
     * Nhân sự hoặc huấn luyện viên thuộc phạm vi mục tiêu.
     */
    STAFF,
    /** Chỉ dùng nội bộ cho target USER/ROLE (gửi trực tiếp tới tài khoản); client không được gửi giá trị này. */
    DIRECT;

    public boolean requestable() {
        return this != DIRECT;
    }
}
