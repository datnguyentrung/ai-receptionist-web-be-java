package com.dat.ai_receptionist_web.enums.Core;

import lombok.Getter;

/**
 * Giới tính của người dùng hoặc học viên.
 */
@Getter
public enum Gender {
    /**
     * Giới tính nam.
     */
    MALE("Nam"),
    /**
     * Giới tính nữ.
     */
    FEMALE("Nữ"),
    /**
     * Giới tính khác.
     */
    OTHER("Khác");

    /**
     * Nhãn hiển thị tiếng Việt của giới tính.
     */
    private final String label;

    Gender(String label) {
        this.label = label;
    }

}
