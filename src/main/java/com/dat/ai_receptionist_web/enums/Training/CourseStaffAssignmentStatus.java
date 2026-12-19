package com.dat.ai_receptionist_web.enums.Training;

/**
 * Trạng thái phân công nhân sự giảng dạy cho khóa học.
 */
public enum CourseStaffAssignmentStatus {
    /**
     * Chờ bắt đầu hiệu lực.
     */
    PENDING,
    /**
     * Đang hoạt động.
     */
    ACTIVE,
    /**
     * Tạm ngưng phân công.
     */
    SUSPENDED,
    /**
     * Đã kết thúc phân công.
     */
    ENDED,
    /**
     * Đã hủy phân công.
     */
    CANCELLED;

    public boolean isActiveLike() {
        return this == ACTIVE;
    }

    public boolean blocksNewAssignment() {
        return this == ACTIVE || this == PENDING || this == SUSPENDED;
    }

    public boolean isCancelled() {
        return this == CANCELLED;
    }

    /**
     * Historical policy access is valid only for assignments that were actually effective.
     * PENDING/SUSPENDED/CANCELLED must not grant course data access.
     */
    public boolean allowsPolicyAccess() {
        return this == ACTIVE || this == ENDED;
    }
}
