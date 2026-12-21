package com.dat.ai_receptionist_web.enums.Infrastructure;

/**
 * Loại projection dữ liệu bất đồng bộ được xử lý trong hệ thống.
 */
public enum ProjectionType {
    /**
     * Bảng xếp hạng rèn luyện / hạnh kiểm.
     */
    LEADERBOARD_CONDUCT,
    /**
     * Bảng xếp hạng thể lực.
     */
    LEADERBOARD_FITNESS,
    /**
     * Dữ liệu thành viên trên bảng xếp hạng.
     */
    LEADERBOARD_MEMBER,
    /**
     * Thử lại vô hiệu hóa bộ nhớ đệm (epoch bump) cho các domain bảo mật.
     */
    CACHE_INVALIDATION,
    /**
     * Tạo thông báo từ sự kiện nghiệp vụ.
     */
    NOTIFICATION_CREATE
}
