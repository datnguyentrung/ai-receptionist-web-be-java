package com.dat.ai_receptionist_web.enums.Training;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Nhóm cấu hình tùy chọn nhận thông báo của người dùng.
 */
@Getter
@RequiredArgsConstructor
public enum NotificationPreferenceGroup {
    /**
     * Thông báo điểm danh và chuyên cần.
     */
    ATTENDANCE("Điểm danh & Chuyên cần", false, true),
    /**
     * Thông báo lịch học và đơn nghỉ.
     */
    CLASS_SCHEDULE("Lịch học & Đơn nghỉ", false, true),
    /**
     * Thông báo lịch tập hàng tuần.
     */
    WEEKLY_SCHEDULE("Lịch tập hàng tuần", false, false),
    /**
     * Thông báo gói học và học phí.
     */
    TUITION("Gói học & Học phí", false, true),
    /**
     * Thông báo ví và giao dịch tài chính.
     */
    FINANCE("Ví & Giao dịch tài chính", false, true),
    /**
     * Thông báo thi nâng đai.
     */
    BELT_EXAM("Thi nâng đai", false, true),
    /**
     * Thông báo phân công và chấm công huấn luyện viên.
     */
    STAFF_ASSIGNMENT("Phân công & Chấm công HLV", false, true),
    /**
     * Thông báo khách hàng tiềm năng và học thử.
     */
    CRM("Khách hàng tiềm năng & Học thử", false, true),
    /**
     * Thông báo marketing và KPI.
     */
    MARKETING("Marketing & KPI", false, true),
    /**
     * Thông báo chung.
     */
    ANNOUNCEMENT("Thông báo chung", false, true),
    /**
     * Thông báo bảo mật tài khoản.
     */
    SECURITY("Bảo mật tài khoản", true, true),
    /**
     * Thông báo hệ thống và cảnh báo thiết bị.
     */
    SYSTEM("Hệ thống & Cảnh báo thiết bị", true, true);

    /**
     * Tên nhóm hiển thị bằng tiếng Việt.
     */
    private final String labelVi;
    /**
     * Đánh dấu nhóm thông báo bắt buộc không cho phép tắt.
     */
    private final boolean mandatory;
    /**
     * Trạng thái bật mặc định của nhóm thông báo.
     */
    private final boolean defaultEnabled;
}
