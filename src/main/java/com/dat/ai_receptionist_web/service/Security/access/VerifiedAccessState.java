package com.dat.ai_receptionist_web.service.Security.access;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.UUID;

public record VerifiedAccessState(
        UUID userId,
        UUID sessionId,
        UUID tenantId,
        UUID activeUserPersonId,
        UUID activePersonId,
        String activeRelationshipType
) {
    public static final String REQUEST_ATTRIBUTE = VerifiedAccessState.class.getName();

    public static Optional<VerifiedAccessState> fromRequest() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return Optional.empty();
        }
        Object value = attrs.getRequest().getAttribute(REQUEST_ATTRIBUTE);
        return value instanceof VerifiedAccessState state ? Optional.of(state) : Optional.empty();
    }
}
