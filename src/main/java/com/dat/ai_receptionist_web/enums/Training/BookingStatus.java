package com.dat.ai_receptionist_web.enums.Training;

/**
 * Trạng thái lượt đặt chỗ buổi học.
 */
public enum BookingStatus {
    /**
     * Đã giữ chỗ.
     */
    RESERVED,
    /**
     * Đã hủy đặt chỗ.
     */
    CANCELLED,
    /**
     * Đã tất toán hoặc hoàn tất xử lý buổi học.
     */
    SETTLED
}
