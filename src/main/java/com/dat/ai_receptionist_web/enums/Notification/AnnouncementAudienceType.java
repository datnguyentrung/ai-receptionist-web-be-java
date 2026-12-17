package com.dat.ai_receptionist_web.enums.Notification;

public enum AnnouncementAudienceType {
    STUDENT,
    GUARDIAN,
    STAFF,
    /** Chỉ dùng nội bộ cho target USER/ROLE (gửi trực tiếp tới tài khoản); client không được gửi giá trị này. */
    DIRECT;

    public boolean requestable() {
        return this != DIRECT;
    }
}
