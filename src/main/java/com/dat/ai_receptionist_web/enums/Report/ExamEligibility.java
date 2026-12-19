package com.dat.ai_receptionist_web.enums.Report;

/**
 * Trạng thái đủ điều kiện dự thi nâng đai của học viên.
 */
public enum ExamEligibility {
    /**
     * Chưa xác định hoặc không áp dụng.
     */
    NONE,
    /**
     * Đang chờ xét duyệt điều kiện.
     */
    PENDING,
    /**
     * Không đủ điều kiện dự thi.
     */
    NOT_ELIGIBLE,
    /**
     * Đủ điều kiện dự thi.
     */
    ELIGIBLE,
    /**
     * Được miễn xét điều kiện dự thi.
     */
    EXEMPTED
}
