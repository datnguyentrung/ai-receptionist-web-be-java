package com.dat.ai_receptionist_web.cache;

import java.util.Locale;

/**
 * Logical cache domains used for epoch-based invalidation and feature flags.
 */
public enum CacheDomain {
    RBAC,
    PERSON,
    BRANCH,
    POSITION,
    COURSE,
    PLAN,
    SCHEDULE,
    ENROLLMENT,
    SESSION,
    /** Attendance records and timesheets (check-in, manual attendance); used by attendance-derived statistics. */
    ATTENDANCE,
    STAFF,
    LEAD,
    MARKETING,
    DEVICE,
    TENANT_CFG,
    PLATFORM_OWNER,
    PERMISSION;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
