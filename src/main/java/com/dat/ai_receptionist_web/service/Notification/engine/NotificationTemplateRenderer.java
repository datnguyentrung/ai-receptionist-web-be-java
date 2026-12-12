package com.dat.ai_receptionist_web.service.Notification.engine;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class NotificationTemplateRenderer {
    public static final int MAX_TITLE_LENGTH = 150;
    public static final int MAX_BODY_LENGTH = 1000;
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");

    public String stripValidPlaceholders(String template) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return PLACEHOLDER_PATTERN.matcher(template).replaceAll("");
    }

    public Set<String> extractPlaceholders(String template) {
        if (template == null || template.isEmpty()) {
            return Set.of();
        }
        Set<String> placeholders = new LinkedHashSet<>();
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        while (matcher.find()) {
            placeholders.add(matcher.group(1));
        }
        return Set.copyOf(placeholders);
    }

    public RenderedText render(NotificationTemplate template, Map<String, Object> variables) {
        Map<String, Object> safeVars = variables == null ? Map.of() : variables;
        for (String required : template.requiredVariables()) {
            Object value = safeVars.get(required);
            if (value == null || (value instanceof CharSequence cs && cs.toString().isBlank())) {
                throw new NotificationTemplateException(
                        "Missing required template variable '" + required + "' for event "
                                + template.eventCode() + " [" + template.variant() + "]");
            }
        }
        String renderedTitle = renderString(template.titleTemplate(), safeVars, template, "title");
        String renderedBody = renderString(template.bodyTemplate(), safeVars, template, "body");
        if (renderedTitle.length() > MAX_TITLE_LENGTH) {
            throw new NotificationTemplateException(
                    "Rendered title exceeds " + MAX_TITLE_LENGTH + " chars for event "
                            + template.eventCode() + " [" + template.variant() + "]");
        }
        if (renderedBody.length() > MAX_BODY_LENGTH) {
            throw new NotificationTemplateException(
                    "Rendered body exceeds " + MAX_BODY_LENGTH + " chars for event "
                            + template.eventCode() + " [" + template.variant() + "]");
        }
        return new RenderedText(renderedTitle, renderedBody);
    }

    private String renderString(String rawTemplate, Map<String, Object> variables,
                                NotificationTemplate template, String fieldName) {
        if (stripValidPlaceholders(rawTemplate).contains("{{") || stripValidPlaceholders(rawTemplate).contains("}}")) {
            throw new NotificationTemplateException(
                    "Unresolved placeholder in raw template " + fieldName
                            + " for event " + template.eventCode() + " [" + template.variant() + "]");
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(rawTemplate);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!template.requiredVariables().contains(key) && !template.optionalVariables().contains(key)) {
                throw new NotificationTemplateException(
                        "Undeclared placeholder '{{" + key + "}}' in " + fieldName
                                + " for event " + template.eventCode() + " [" + template.variant() + "]");
            }
            Object value = variables.get(key);
            String replacement = value == null ? "" : String.valueOf(value);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public record RenderedText(String title, String body) {
    }
}
