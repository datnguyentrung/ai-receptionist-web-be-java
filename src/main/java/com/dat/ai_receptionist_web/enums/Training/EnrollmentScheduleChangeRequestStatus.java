package com.dat.ai_receptionist_web.enums.Training;

/**
 * Trạng thái yêu cầu thay đổi lịch học của đăng ký học.
 */
public enum EnrollmentScheduleChangeRequestStatus {
    /**
     * Đang chờ duyệt.
     */
    PENDING,
    /**
     * Đã phê duyệt.
     */
    APPROVED,
    /**
     * Đã từ chối.
     */
    REJECTED,
    /**
     * Đã hủy yêu cầu.
     */
    CANCELLED
}
