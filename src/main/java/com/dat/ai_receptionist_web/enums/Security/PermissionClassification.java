package com.dat.ai_receptionist_web.enums.Security;

/**
 * Phân loại mức độ hiển thị và phạm vi quản trị của quyền trong hệ thống.
 */
public enum PermissionClassification {
    /** Quyền nghiệp vụ hiển thị và cấu hình trong giao diện quản trị vai trò của tenant. */
    BUSINESS,
    /** Quyền kỹ thuật/nội bộ, ẩn khỏi UI quản trị vai trò thông thường và được bảo toàn khi replace. */
    INTERNAL,
    /** Quyền cấp nền tảng, chỉ dành cho Platform Owner trên vai trò SYSTEM_ADMIN. */
    PLATFORM_ONLY
}
