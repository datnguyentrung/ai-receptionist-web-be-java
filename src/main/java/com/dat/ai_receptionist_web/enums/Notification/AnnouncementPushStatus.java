package com.dat.ai_receptionist_web.enums.Notification;

/** Trạng thái push của một delivery unit (một tài khoản trong một announcement). */
public enum AnnouncementPushStatus {
    PENDING,
    PROCESSING,
    ACCEPTED,
    FAILED,
    SKIPPED,
    /** Recipient phụ của cùng tài khoản: push đã được gom vào recipient dẫn đầu. */
    COALESCED
}
