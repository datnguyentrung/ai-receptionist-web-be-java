package com.dat.ai_receptionist_web.enums.Finance;

/**
 * Loại giao dịch phát sinh trên ví điện tử.
 */
public enum WalletTransactionType {
    /**
     * Nạp tiền vào ví.
     */
    TOP_UP,
    /**
     * Thanh toán mua gói tập luyện.
     */
    TRAINING_PLAN_PURCHASE,
    /**
     * Thanh toán mua gói tiện ích / dịch vụ bổ sung.
     */
    TRAINING_ADDON_PURCHASE,
    /**
     * Thanh toán mua vật tư.
     */
    SUPPLY_PURCHASE,
    /**
     * Hoàn tiền về ví.
     */
    REFUND,
    /**
     * Điều chỉnh số dư thủ công.
     */
    MANUAL_ADJUSTMENT
}
