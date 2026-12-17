package com.dat.ai_receptionist_web.error.code;

import com.dat.ai_receptionist_web.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@RequiredArgsConstructor
public enum AnnouncementErrorCode implements ErrorCode {
    ANNOUNCEMENT_INVALID_TARGET("ANNOUNCEMENT_INVALID_TARGET", HttpStatus.BAD_REQUEST,
            "Invalid announcement target", "Announcement target is invalid"),
    ANNOUNCEMENT_INVALID_AUDIENCE("ANNOUNCEMENT_INVALID_AUDIENCE", HttpStatus.BAD_REQUEST,
            "Invalid announcement audience", "Announcement audience is invalid"),
    ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED("ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED", HttpStatus.BAD_REQUEST,
            "Too many announcement targets", "Announcement target limit exceeded"),
    ANNOUNCEMENT_INVALID_CONTENT("ANNOUNCEMENT_INVALID_CONTENT", HttpStatus.BAD_REQUEST,
            "Invalid announcement content", "Announcement title or body is invalid"),
    ANNOUNCEMENT_ACCESS_DENIED("ANNOUNCEMENT_ACCESS_DENIED", HttpStatus.FORBIDDEN,
            "Announcement access denied", "You are not allowed to send to this announcement scope"),
    ANNOUNCEMENT_URGENT_ACCESS_DENIED("ANNOUNCEMENT_URGENT_ACCESS_DENIED", HttpStatus.FORBIDDEN,
            "Urgent announcement denied", "You are not allowed to send urgent announcements"),
    ANNOUNCEMENT_TARGET_NOT_FOUND("ANNOUNCEMENT_TARGET_NOT_FOUND", HttpStatus.NOT_FOUND,
            "Announcement target not found", "Announcement target was not found"),
    ANNOUNCEMENT_NOT_FOUND("ANNOUNCEMENT_NOT_FOUND", HttpStatus.NOT_FOUND,
            "Announcement not found", "Announcement not found"),
    ANNOUNCEMENT_IDEMPOTENCY_CONFLICT("ANNOUNCEMENT_IDEMPOTENCY_CONFLICT", HttpStatus.CONFLICT,
            "Announcement idempotency conflict", "clientRequestId was already used with a different request"),
    ANNOUNCEMENT_NO_RECIPIENTS("ANNOUNCEMENT_NO_RECIPIENTS", HttpStatus.UNPROCESSABLE_ENTITY,
            "No announcement recipients", "The selected scope has no eligible recipients"),
    ANNOUNCEMENT_RETRY_NOT_ALLOWED("ANNOUNCEMENT_RETRY_NOT_ALLOWED", HttpStatus.CONFLICT,
            "Announcement retry not allowed", "There is no failed push eligible for retry"),
    ANNOUNCEMENT_RATE_LIMIT_EXCEEDED("ANNOUNCEMENT_RATE_LIMIT_EXCEEDED", HttpStatus.TOO_MANY_REQUESTS,
            "Announcement rate limit exceeded", "Too many announcements were sent recently");

    private final String code;
    private final HttpStatus status;
    private final String title;
    private final String defaultDetail;

    @Override public String code() { return code; }
    @Override public HttpStatus status() { return status; }
    @Override public String title() { return title; }
    @Override public String defaultDetail() { return defaultDetail; }
}
