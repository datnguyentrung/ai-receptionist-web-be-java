package com.dat.ai_receptionist_web.enums.Notification;

/** Phạm vi đối tượng của một thông báo chủ động (Manual Announcement). */
public enum AnnouncementTargetType {
    /**
     * Toàn bộ trung tâm (tenant) hiện tại.
     */
    TENANT(false),
    /**
     * Một chi nhánh/cơ sở cụ thể.
     */
    BRANCH(true),
    /**
     * Một khóa học cụ thể.
     */
    COURSE(true),
    /**
     * Một lịch khóa học cụ thể.
     */
    COURSE_SCHEDULE(true),
    /**
     * Một lịch lớp học cụ thể.
     */
    CLASS_SCHEDULE(true),
    /**
     * Một buổi học cụ thể.
     */
    CLASS_SESSION(true),
    /**
     * Một kế hoạch đào tạo cụ thể.
     */
    TRAINING_PLAN(true),
    /**
     * Một hồ sơ cá nhân cụ thể.
     */
    PERSON(true),
    /**
     * Một tài khoản người dùng cụ thể.
     */
    USER(true),
    /**
     * Nhóm người dùng theo mã vai trò (roleCode).
     */
    ROLE(false);

    /**
     * Cho biết loại đối tượng này có bắt buộc truyền ID định danh (UUID) hay không.
     */
    private final boolean requiresId;

    AnnouncementTargetType(boolean requiresId) {
        this.requiresId = requiresId;
    }

    /** TENANT lấy từ access context, ROLE dùng roleCode; các loại còn lại bắt buộc UUID. */
    public boolean requiresId() {
        return requiresId;
    }
}
