package com.dat.ai_receptionist_web.enums.Marketing;

/**
 * Chỉ số có thể giao KPI.
 */
public enum MarketingTargetType {
    /** Số bài đăng phân biệt, tính cả đóng góp cá nhân. */
    CONTENT_PUBLISHED,
    /** Số Lead hợp lệ được ghi nhận. */
    LEAD_GENERATED,
    /** Số học viên mới đã đăng ký và đóng phí hợp lệ. */
    PAID_ENROLLMENT,
    /** Số bài đăng chịu trách nhiệm chính. */
    CONTENT_PRIMARY,
    /** Số bài đăng tham gia, không bao gồm trách nhiệm chính. */
    CONTENT_PARTICIPATED
}
