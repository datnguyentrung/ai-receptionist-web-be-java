package com.dat.ai_receptionist_web.enums.Finance;

/**
 * Trạng thái xử lý của yêu cầu nạp tiền vào ví.
 */
public enum WalletTopUpRequestStatus {
    /**
     * Bản nháp, chưa gửi duyệt.
     */
    DRAFT,
    /**
     * Đang chờ duyệt.
     */
    PENDING,
    /**
     * Đã được duyệt.
     */
    APPROVED,
    /**
     * Đã bị từ chối.
     */
    REJECTED
}

