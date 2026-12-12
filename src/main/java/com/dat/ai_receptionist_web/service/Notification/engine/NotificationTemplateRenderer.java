package com.dat.ai_receptionist_web.service.Notification.engine;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class NotificationTemplateRenderer {
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");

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
        return new RenderedText(renderedTitle, renderedBody);
    }

    private String renderString(String rawTemplate, Map<String, Object> variables,
                                NotificationTemplate template, String fieldName) {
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
        String result = sb.toString();
        if (result.contains("{{") || result.contains("}}")) {
            throw new NotificationTemplateException(
                    "Unresolved placeholder remains in rendered " + fieldName
                            + " for event " + template.eventCode() + " [" + template.variant() + "]");
        }
        return result;
    }

    public record RenderedText(String title, String body) {
    }
}
