package com.dat.ai_receptionist_web.enums.Marketing;

/**
 * Trạng thái tồn tại của bài đăng.
 */
public enum MarketingContentStatus {
    /** Đã xuất bản. */
    PUBLISHED,
    /** Tạm thời không truy cập được. */
    UNAVAILABLE,
    /** Đã xác nhận xóa trên nền tảng. */
    DELETED,
    /** Trung tâm ngừng theo dõi; vẫn giữ lịch sử. */
    ARCHIVED
}
