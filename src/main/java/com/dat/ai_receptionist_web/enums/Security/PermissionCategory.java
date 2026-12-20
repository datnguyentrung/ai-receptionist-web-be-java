package com.dat.ai_receptionist_web.enums.Security;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Nhóm chức năng nghiệp vụ dùng để gom các model quyền trên giao diện quản trị.
 */
@Getter
@RequiredArgsConstructor
public enum PermissionCategory {
    TRAINING("Đào tạo", 1),
    PEOPLE("Nhân sự & Học viên", 2),
    TRAINING_ACTIVITY("Hoạt động & Thi đấu", 3),
    FINANCE("Tài chính & Ví", 4),
    COMMUNICATION("Thông báo & Liên lạc", 5),
    MARKETING("Marketing & Tuyển sinh", 6),
    KNOWLEDGE("Kho tri thức AI", 7),
    ANALYTICS("Báo cáo & Thống kê", 8),
    ACCESS_CONTROL("Phân quyền & Vai trò", 9),
    SYSTEM("Hệ thống", 10);

    private final String label;
    private final int displayOrder;
}
