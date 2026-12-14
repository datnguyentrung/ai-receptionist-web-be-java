package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;

import java.util.Set;

public record NotificationTemplate(
        String eventCode,
        String variant,
        String sourceFile,
        NotificationType notificationType,
        String referenceType,
        TargetSource recipientStrategy,
        String titleTemplate,
        String bodyTemplate,
        Set<String> requiredVariables,
        Set<String> optionalVariables,
        PayloadSpec payloadSpec
) {
    public static final String DEFAULT_VARIANT = "DEFAULT";

    public NotificationTemplate {
        requiredVariables = Set.copyOf(requiredVariables);
        optionalVariables = Set.copyOf(optionalVariables);
    }

    public enum PayloadMode {
        OBJECT,
        ARRAY
    }

    public record PayloadSpec(
            PayloadMode mode,
            Set<String> requiredFields,
            Set<String> optionalFields
    ) {
        public PayloadSpec {
            mode = mode == null ? PayloadMode.OBJECT : mode;
            requiredFields = requiredFields == null ? Set.of() : Set.copyOf(requiredFields);
            optionalFields = optionalFields == null ? Set.of() : Set.copyOf(optionalFields);
        }
    }
}
