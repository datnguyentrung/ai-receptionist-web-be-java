package com.dat.ai_receptionist_web.enums.Finance;

/**
 * Hình thức tạo yêu cầu nạp tiền vào ví.
 */
public enum WalletTopUpRequestMode {
    /**
     * Phụ huynh / người giám hộ gửi yêu cầu nạp tiền.
     */
    GUARDIAN_REQUEST,
    /**
     * Nhân viên thực hiện nạp tiền trực tiếp.
     */
    STAFF_DIRECT
}

