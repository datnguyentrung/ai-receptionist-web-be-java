package com.dat.ai_receptionist_web.enums.Notification;

/** Phạm vi đối tượng của một thông báo chủ động (Manual Announcement). */
public enum AnnouncementTargetType {
    TENANT(false),
    BRANCH(true),
    COURSE(true),
    COURSE_SCHEDULE(true),
    CLASS_SCHEDULE(true),
    CLASS_SESSION(true),
    TRAINING_PLAN(true),
    PERSON(true),
    USER(true),
    ROLE(false);

    private final boolean requiresId;

    AnnouncementTargetType(boolean requiresId) {
        this.requiresId = requiresId;
    }

    /** TENANT lấy từ access context, ROLE dùng roleCode; các loại còn lại bắt buộc UUID. */
    public boolean requiresId() {
        return requiresId;
    }
}
