package com.dat.ai_receptionist_web.enums.Training;

/**
 * Nguồn tạo lượt đặt chỗ buổi học.
 */
public enum BookingSource {
    /**
     * Đặt chỗ tự động từ lịch học cố định.
     */
    RECURRING,
    /**
     * Đặt chỗ học bù.
     */
    MAKEUP,
    /**
     * Đặt chỗ do quản trị viên tạo thủ công.
     */
    ADMIN
}
