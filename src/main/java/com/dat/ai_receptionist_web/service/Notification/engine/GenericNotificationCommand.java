package com.dat.ai_receptionist_web.service.Notification.engine;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public record GenericNotificationCommand(
        NotificationEventCode eventCode,
        String variant,
        String referenceId,
        NotificationRecipients recipients,
        Map<String, Object> variables,
        Map<String, Object> payloadFields,
        List<?> arrayPayload
) implements NotificationCommand {
    public GenericNotificationCommand {
        Objects.requireNonNull(eventCode, "eventCode must not be null");
        variant = (variant == null || variant.isBlank()) ? NotificationTemplate.DEFAULT_VARIANT : variant;
        Objects.requireNonNull(recipients, "recipients must not be null");
        variables = variables == null ? Map.of() : Map.copyOf(variables);
        payloadFields = payloadFields == null ? Map.of() : Map.copyOf(payloadFields);
        arrayPayload = arrayPayload == null ? null : List.copyOf(arrayPayload);
    }
}
