package com.dat.ai_receptionist_web.enums.Marketing;

/**
 * Kết quả đồng bộ chỉ số.
 */
public enum MarketingSyncStatus {
    /** Chưa đồng bộ thành công. */
    PENDING,
    /** Lần đồng bộ gần nhất thành công. */
    SUCCESS,
    /** Đồng bộ lỗi; có thể retry. */
    FAILED,
    /** Nền tảng hoặc loại bài không hỗ trợ. */
    UNSUPPORTED
}
