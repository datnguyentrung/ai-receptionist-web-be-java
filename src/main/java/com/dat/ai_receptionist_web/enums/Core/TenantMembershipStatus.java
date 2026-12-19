package com.dat.ai_receptionist_web.enums.Core;

/**
 * Trạng thái tư cách thành viên của người dùng tại một tenant.
 */
public enum TenantMembershipStatus {
    /**
     * Đang hoạt động bình thường.
     */
    ACTIVE,
    /**
     * Đang bị tạm ngưng.
     */
    SUSPENDED,
    /**
     * Đã bị thu hồi quyền thành viên.
     */
    REVOKED
}
