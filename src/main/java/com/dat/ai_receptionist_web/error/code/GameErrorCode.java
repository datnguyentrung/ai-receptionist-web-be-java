package com.dat.ai_receptionist_web.error.code;

import com.dat.ai_receptionist_web.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum GameErrorCode implements ErrorCode {
    CATALOG_VERSION_MISMATCH(HttpStatus.CONFLICT, "Catalog Version Mismatch", "Client game catalog version does not match server catalog version."),
    REVISION_CONFLICT(HttpStatus.CONFLICT, "Revision Conflict", "Run or profile state has been modified by another request. Please refresh."),
    CHAPTER_LOCKED(HttpStatus.FORBIDDEN, "Chapter Locked", "Requested chapter is not unlocked for this player."),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "Invalid State Transition", "Requested action is not allowed in the current run state."),
    OFFER_ALREADY_SELECTED(HttpStatus.CONFLICT, "Offer Already Selected", "This skill offer has already been resolved."),
    INVALID_SKILL_CHOICE(HttpStatus.BAD_REQUEST, "Invalid Skill Choice", "Selected option is not valid for this skill offer."),
    ULTIMATE_NOT_OWNED(HttpStatus.FORBIDDEN, "Ultimate Not Owned", "Player does not own the requested ultimate."),
    SKIN_NOT_OWNED(HttpStatus.FORBIDDEN, "Skin Not Owned", "Player does not own the requested skin."),
    INSUFFICIENT_COINS(HttpStatus.BAD_REQUEST, "Insufficient Coins", "Not enough coins to complete this action."),
    VERIFICATION_REJECTED(HttpStatus.UNPROCESSABLE_ENTITY, "Verification Rejected", "Gameplay submission failed server verification."),
    RUN_NOT_FOUND(HttpStatus.NOT_FOUND, "Run Not Found", "Game run was not found."),
    ATTEMPT_NOT_FOUND(HttpStatus.NOT_FOUND, "Attempt Not Found", "Boss attempt was not found."),
    ATTEMPT_LEASE_CONFLICT(HttpStatus.CONFLICT, "Attempt Lease Conflict", "An active unexpired mission attempt lease exists on another device."),
    MISSION_SLOT_NOT_FOUND(HttpStatus.NOT_FOUND, "Mission Slot Not Found", "Daily mission slot was not found."),
    MISSION_SWAP_NOT_ALLOWED(HttpStatus.CONFLICT, "Mission Swap Not Allowed", "Daily mission slot cannot be swapped."),
    ENTITLEMENT_NOT_AVAILABLE(HttpStatus.CONFLICT, "Entitlement Not Available", "Target mission reward entitlement is not available."),
    DIFFICULTY_LOCKED(HttpStatus.FORBIDDEN, "Difficulty Locked", "Requested mission difficulty is not unlocked for this student."),
    DAILY_QUOTA_EXHAUSTED(HttpStatus.CONFLICT, "Daily Quota Exhausted", "Daily effort or duration cap has been reached."),
    ATTEMPT_EXPIRED(HttpStatus.CONFLICT, "Attempt Expired", "Mission attempt lease has expired."),
    SELF_ATTENDANCE_FORBIDDEN(HttpStatus.FORBIDDEN, "Self Attendance Forbidden", "Students cannot confirm their own attendance."),
    ATTENDANCE_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "Attendance Already Confirmed", "Attendance for this class session has already been confirmed."),
    CLASS_SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, "Class Session Not Found", "Class session was not found in this tenant."),
    STUDENT_NOT_IN_TENANT(HttpStatus.NOT_FOUND, "Student Not Found", "Student was not found in this tenant.");

    private final HttpStatus status;
    private final String title;
    private final String defaultDetail;

    GameErrorCode(HttpStatus status, String title, String defaultDetail) {
        this.status = status;
        this.title = title;
        this.defaultDetail = defaultDetail;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public String defaultDetail() {
        return defaultDetail;
    }
}
