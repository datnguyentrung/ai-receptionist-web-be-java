package com.dat.ai_receptionist_web.enums.Training;

/**
 * Phân loại mục đích của đơn xin nghỉ hoặc học bù.
 */
public enum LeaveRequestPurpose {

    // Xin về sớm trước khi buổi tập kết thúc.
    EARLY_LEAVE,

    // Xin nghỉ toàn bộ buổi tập.
    LEAVE,

    // Đăng ký học bù cho buổi tập đã nghỉ.
    MAKEUP
}