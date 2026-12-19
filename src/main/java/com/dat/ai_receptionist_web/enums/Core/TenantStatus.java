package com.dat.ai_receptionist_web.enums.Core;

/**
 * Trạng thái hoạt động của tenant.
 */
public enum TenantStatus {
    /**
     * Đang hoạt động bình thường.
     */
    ACTIVE,
    /**
     * Ngừng hoạt động.
     */
    INACTIVE,
    /**
     * Đang bị tạm khóa.
     */
    SUSPENDED
}
