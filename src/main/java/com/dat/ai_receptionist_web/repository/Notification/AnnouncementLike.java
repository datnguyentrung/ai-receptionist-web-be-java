package com.dat.ai_receptionist_web.repository.Notification;

import java.util.Locale;

/** Tạo mẫu LIKE an toàn: escape % _ và ký tự escape '!' để keyword của người dùng không thành wildcard. */
final class AnnouncementLike {
    private AnnouncementLike() {
    }

    static String contains(String keyword) {
        String k = keyword.trim().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + k + "%";
    }
}
