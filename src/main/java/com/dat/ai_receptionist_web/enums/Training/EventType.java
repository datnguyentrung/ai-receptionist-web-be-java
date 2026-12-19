package com.dat.ai_receptionist_web.enums.Training;

/**
 * NEW         : học viên bắt đầu học tại trung tâm lần đầu.
 * LEAVE       : học viên chính thức nghỉ.
 * REACTIVATED : học viên đã từng nghỉ và quay lại học.
 */
public enum EventType {
    /**
     * Học viên bắt đầu học tại trung tâm lần đầu.
     */
    NEW,
    /**
     * Học viên chính thức nghỉ học.
     */
    LEAVE,
    /**
     * Học viên đã từng nghỉ và quay lại học.
     */
    REACTIVATED
}
