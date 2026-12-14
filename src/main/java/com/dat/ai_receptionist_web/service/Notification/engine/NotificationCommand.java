package com.dat.ai_receptionist_web.service.Notification.engine;

import java.util.List;
import java.util.Map;

public interface NotificationCommand {
    NotificationEventCode eventCode();

    default String variant() {
        return NotificationTemplate.DEFAULT_VARIANT;
    }

    String referenceId();

    default String occurrenceKey() {
        return null;
    }

    NotificationRecipients recipients();

    default Map<String, Object> variables() {
        return Map.of();
    }

    default Map<String, Object> payloadFields() {
        return Map.of();
    }

    default List<?> arrayPayload() {
        return null;
    }
}
