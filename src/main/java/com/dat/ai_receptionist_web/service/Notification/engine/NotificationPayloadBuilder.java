package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplate.PayloadMode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplate.PayloadSpec;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class NotificationPayloadBuilder {
    private final ObjectMapper objectMapper;

    public String build(NotificationTemplate template, Map<String, Object> payloadFields, List<?> arrayPayload) {
        PayloadSpec spec = template.payloadSpec();
        if (spec.mode() == PayloadMode.ARRAY) {
            if (arrayPayload == null) {
                throw new NotificationTemplateException(
                        "Array payload is required for event " + template.eventCode()
                                + " [" + template.variant() + "]");
            }
            return serialize(arrayPayload, template);
        }

        Map<String, Object> safeFields = payloadFields == null ? Map.of() : payloadFields;
        Map<String, Object> result = new LinkedHashMap<>();

        for (String required : spec.requiredFields()) {
            Object value = resolveField(required, safeFields, template);
            if (value == null) {
                throw new NotificationTemplateException(
                        "Missing required payload field '" + required + "' for event "
                                + template.eventCode() + " [" + template.variant() + "]");
            }
            result.put(required, value);
        }

        for (String optional : spec.optionalFields()) {
            Object value = resolveField(optional, safeFields, template);
            if (value != null) {
                result.put(optional, value);
            }
        }

        return serialize(result, template);
    }

    private Object resolveField(String fieldName, Map<String, Object> safeFields, NotificationTemplate template) {
        if ("event".equals(fieldName) && !safeFields.containsKey("event")) {
            return template.eventCode();
        }
        return safeFields.get(fieldName);
    }

    private String serialize(Object value, NotificationTemplate template) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(
                    "Cannot serialize notification payload for event " + template.eventCode(), e);
        }
    }
}
