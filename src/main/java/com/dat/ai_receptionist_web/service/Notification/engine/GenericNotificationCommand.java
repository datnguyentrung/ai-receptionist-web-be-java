package com.dat.ai_receptionist_web.service.Notification.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record GenericNotificationCommand(
        NotificationEventCode eventCode,
        String variant,
        String referenceId,
        String occurrenceKey,
        NotificationRecipients recipients,
        Map<String, Object> variables,
        Map<String, Object> payloadFields,
        List<?> arrayPayload
) implements NotificationCommand {
    public GenericNotificationCommand {
        Objects.requireNonNull(eventCode, "eventCode must not be null");
        variant = (variant == null || variant.isBlank()) ? NotificationTemplate.DEFAULT_VARIANT : variant;
        occurrenceKey = (occurrenceKey == null || occurrenceKey.isBlank()) ? null : occurrenceKey.trim();
        Objects.requireNonNull(recipients, "recipients must not be null");
        variables = variables == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(variables));
        payloadFields = payloadFields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payloadFields));
        arrayPayload = arrayPayload == null ? null : List.copyOf(arrayPayload);
    }

    public GenericNotificationCommand(
            NotificationEventCode eventCode,
            String variant,
            String referenceId,
            NotificationRecipients recipients,
            Map<String, Object> variables,
            Map<String, Object> payloadFields,
            List<?> arrayPayload) {
        this(eventCode, variant, referenceId, null, recipients, variables, payloadFields, arrayPayload);
    }
}
