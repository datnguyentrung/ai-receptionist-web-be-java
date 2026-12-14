package com.dat.ai_receptionist_web.enums.Training;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum NotificationPreferenceGroup {
    ATTENDANCE("Điểm danh & Chuyên cần", false, true),
    CLASS_SCHEDULE("Lịch học & Đơn nghỉ", false, true),
    WEEKLY_SCHEDULE("Lịch tập hàng tuần", false, false),
    TUITION("Gói học & Học phí", false, true),
    FINANCE("Ví & Giao dịch tài chính", false, true),
    BELT_EXAM("Thi nâng đai", false, true),
    STAFF_ASSIGNMENT("Phân công & Chấm công HLV", false, true),
    CRM("Khách hàng tiềm năng & Học thử", false, true),
    MARKETING("Marketing & KPI", false, true),
    ANNOUNCEMENT("Thông báo chung", false, true),
    SECURITY("Bảo mật tài khoản", true, true),
    SYSTEM("Hệ thống & Cảnh báo thiết bị", true, true);

    private final String labelVi;
    private final boolean mandatory;
    private final boolean defaultEnabled;
}
