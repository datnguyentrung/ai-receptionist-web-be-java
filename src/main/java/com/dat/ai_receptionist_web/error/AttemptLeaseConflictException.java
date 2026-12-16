package com.dat.ai_receptionist_web.error;

import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
public class AttemptLeaseConflictException extends ApiException {
    private final UUID activeAttemptId;
    private final String activeDeviceId;
    private final Instant leaseExpiresAt;

    public AttemptLeaseConflictException(UUID activeAttemptId, String activeDeviceId, Instant leaseExpiresAt) {
        super(GameErrorCode.ATTEMPT_LEASE_CONFLICT);
        this.activeAttemptId = activeAttemptId;
        this.activeDeviceId = activeDeviceId;
        this.leaseExpiresAt = leaseExpiresAt;
    }
}
