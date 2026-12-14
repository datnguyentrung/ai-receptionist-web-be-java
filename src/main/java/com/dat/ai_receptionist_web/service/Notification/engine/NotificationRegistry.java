package com.dat.ai_receptionist_web.service.Notification.engine;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class NotificationRegistry {
    private final Map<TemplateKey, NotificationTemplate> templates;

    @Autowired
    public NotificationRegistry(YamlNotificationTemplateLoader loader) {
        this(loader.loadDefaultTemplates());
    }

    public NotificationRegistry(List<NotificationTemplate> loadedTemplates) {
        Map<TemplateKey, NotificationTemplate> index = new LinkedHashMap<>();
        for (NotificationTemplate template : loadedTemplates) {
            TemplateKey key = new TemplateKey(template.eventCode(), template.variant());
            if (index.putIfAbsent(key, template) != null) {
                throw new NotificationTemplateException(
                        "Duplicate template key " + template.eventCode() + " [" + template.variant() + "]");
            }
        }
        this.templates = Collections.unmodifiableMap(index);
    }

    public NotificationTemplate get(NotificationEventCode eventCode) {
        return get(eventCode, NotificationTemplate.DEFAULT_VARIANT);
    }

    public NotificationTemplate get(NotificationEventCode eventCode, String variant) {
        if (eventCode == null) {
            throw new NotificationTemplateException("NotificationEventCode must not be null");
        }
        return get(eventCode.name(), variant);
    }

    public NotificationTemplate get(String eventCode, String variant) {
        if (eventCode == null || eventCode.isBlank()) {
            throw new NotificationTemplateException("Notification eventCode must not be blank");
        }
        String normalizedVariant = (variant == null || variant.isBlank())
                ? NotificationTemplate.DEFAULT_VARIANT
                : variant.trim();
        NotificationTemplate template = templates.get(new TemplateKey(eventCode.trim(), normalizedVariant));
        if (template == null) {
            throw new NotificationTemplateException(
                    "No notification template registered for event '" + eventCode + "' [" + normalizedVariant + "]");
        }
        return template;
    }

    public Collection<NotificationTemplate> all() {
        return templates.values();
    }

    private record TemplateKey(String eventCode, String variant) {
    }
}
