package com.dat.ai_receptionist_web.enums.Training;

/**
 * VALID  : sự kiện có hiệu lực và được sử dụng cho Analytics.
 * VOIDED : sự kiện bị hủy do nhập sai/thao tác nhầm.
 */
public enum EventStatus {
    /**
     * Sự kiện có hiệu lực và được dùng cho thống kê.
     */
    VALID,
    /**
     * Sự kiện bị hủy do nhập sai hoặc thao tác nhầm.
     */
    VOIDED
}