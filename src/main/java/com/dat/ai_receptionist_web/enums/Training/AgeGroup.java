package com.dat.ai_receptionist_web.enums.Training;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Nhóm độ tuổi của học viên.
 */
public enum AgeGroup {

    /** Từ 5 tuổi trở xuống. */
    AGE_5_OR_LESS("<=5"),

    /** Nhóm 6 tuổi. */
    AGE_6("6"),
    /** Nhóm 7 tuổi. */
    AGE_7("7"),
    /** Nhóm 8 tuổi. */
    AGE_8("8"),
    /** Nhóm 9 tuổi. */
    AGE_9("9"),
    /** Nhóm 10 tuổi. */
    AGE_10("10"),
    /** Nhóm 11 tuổi. */
    AGE_11("11"),
    /** Nhóm 12 tuổi. */
    AGE_12("12"),
    /** Nhóm 13 tuổi. */
    AGE_13("13"),
    /** Nhóm 14 tuổi. */
    AGE_14("14"),
    /** Nhóm 15 tuổi. */
    AGE_15("15"),
    /** Nhóm 16 tuổi. */
    AGE_16("16"),
    /** Nhóm 17 tuổi. */
    AGE_17("17"),
    /** Nhóm 18 tuổi. */
    AGE_18("18"),
    /** Nhóm 19 tuổi. */
    AGE_19("19"),
    /** Nhóm 20 tuổi. */
    AGE_20("20"),
    /** Nhóm 21 tuổi. */
    AGE_21("21"),
    /** Nhóm 22 tuổi. */
    AGE_22("22"),
    /** Nhóm 23 tuổi. */
    AGE_23("23"),
    /** Nhóm 24 tuổi. */
    AGE_24("24"),
    /** Nhóm 25 tuổi. */
    AGE_25("25"),
    /** Nhóm 26 tuổi. */
    AGE_26("26"),
    /** Nhóm 27 tuổi. */
    AGE_27("27"),
    /** Nhóm 28 tuổi. */
    AGE_28("28"),
    /** Nhóm 29 tuổi. */
    AGE_29("29"),

    /** Từ 30 tuổi trở lên. */
    AGE_30_OR_MORE(">=30");

    /**
     * Nhãn hiển thị của nhóm tuổi.
     */
    private final String label;

    AgeGroup(String label) {
        this.label = label;
    }

    @JsonValue
    public String getLabel() {
        return label;
    }

    public static AgeGroup fromAge(int age) {
        if (age <= 5) {
            return AGE_5_OR_LESS;
        }

        if (age >= 30) {
            return AGE_30_OR_MORE;
        }

        return AgeGroup.valueOf("AGE_" + age);
    }
}