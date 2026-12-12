package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;

import java.time.format.DateTimeFormatter;

public final class NotificationFormatters {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private NotificationFormatters() {
    }

    public static String attendanceLabel(AttendanceStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case PRESENT -> "Có mặt";
            case ABSENT -> "Vắng mặt";
            case EXCUSED -> "Vắng có phép";
            case MAKEUP -> "Học bù";
            case LATE -> "Đi muộn";
        };
    }

    public static String formatDate(java.time.LocalDate date) {
        return date != null ? date.format(DATE_FORMAT) : "";
    }

    public static String formatDateTime(java.time.LocalDateTime dt) {
        return dt != null ? dt.format(TIME_FORMAT) + " · " + dt.format(DATE_FORMAT) : "";
    }

    public static String formatMoneyVnd(java.math.BigDecimal amount) {
        if (amount == null) {
            return "0đ";
        }
        return java.text.NumberFormat.getInstance(java.util.Locale.forLanguageTag("vi-VN"))
                .format(amount) + "đ";
    }

    public static String formatSession(ClassSession session) {
        if (session == null) {
            return "";
        }
        String start = session.getStartTime() != null ? session.getStartTime().format(TIME_FORMAT) : "";
        String end = session.getEndTime() != null ? session.getEndTime().format(TIME_FORMAT) : "";
        String date = session.getSessionDate() != null ? session.getSessionDate().format(DATE_FORMAT) : "";
        return start + "–" + end + " · " + date;
    }
}
