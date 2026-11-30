package com.dat.ai_receptionist_web.error.code;

import com.dat.ai_receptionist_web.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
@RequiredArgsConstructor
public enum MarketingErrorCode implements ErrorCode {
    MARKETING_NOT_FOUND("MARKETING_NOT_FOUND",HttpStatus.NOT_FOUND,"Marketing resource not found","Marketing resource not found"),
    MARKETING_INVALID_REQUEST("MARKETING_INVALID_REQUEST",HttpStatus.BAD_REQUEST,"Invalid marketing request","Invalid marketing request"),
    MARKETING_CONFLICT("MARKETING_CONFLICT",HttpStatus.CONFLICT,"Marketing conflict","Marketing request conflicts with current state");
    private final String code;
    private final HttpStatus status;
    private final String title;
    private final String defaultDetail;
    public String code() {
        return code;
    }
    public HttpStatus status() {
        return status;
    }
    public String title() {
        return title;
    }
    public String defaultDetail() {
        return defaultDetail;
    }
}
