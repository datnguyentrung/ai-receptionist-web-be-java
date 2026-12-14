package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplate.PayloadMode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplate.PayloadSpec;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

@Component
@RequiredArgsConstructor
public class YamlNotificationTemplateLoader {
    private static final String DEFAULT_LOCATION_PATTERN = "classpath*:notifications/*.yml";

    private final NotificationRecipientEligibilityPolicy eligibilityPolicy;
    private final NotificationTemplateRenderer renderer;

    public List<NotificationTemplate> loadDefaultTemplates() {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver().getResources(DEFAULT_LOCATION_PATTERN);
            if (resources.length == 0) {
                throw new NotificationTemplateException(
                        "No notification template YAML files found at " + DEFAULT_LOCATION_PATTERN);
            }
            Arrays.sort(resources, Comparator.comparing(r -> Objects.requireNonNullElse(r.getFilename(), "")));
            return loadFromResources(resources, true);
        } catch (IOException e) {
            throw new NotificationTemplateException("Failed to scan notification template YAML files", e);
        }
    }

    public List<NotificationTemplate> loadFromResources(Resource[] resources, boolean requireAllEventCodes) {
        List<NotificationTemplate> loaded = new ArrayList<>();
        Set<String> seenEventCodes = new HashSet<>();

        for (Resource resource : resources) {
            String sourceName = resource.getFilename() != null ? resource.getFilename() : resource.getDescription();
            Map<String, Object> root = parseYaml(resource, sourceName);
            Object notificationsObj = root.get("notifications");
            if (!(notificationsObj instanceof Map<?, ?> notificationsMap) || notificationsMap.isEmpty()) {
                throw new NotificationTemplateException(
                        "File '" + sourceName + "' must contain a non-empty 'notifications' map");
            }
            for (Map.Entry<?, ?> entry : notificationsMap.entrySet()) {
                String eventCode = asNonBlankString(entry.getKey(), sourceName, "event key");
                validateEventCode(eventCode, sourceName);
                if (!seenEventCodes.add(eventCode)) {
                    throw new NotificationTemplateException(
                            "Duplicate notification event '" + eventCode + "' in file '" + sourceName + "'");
                }
                if (!(entry.getValue() instanceof Map<?, ?> eventDef)) {
                    throw new NotificationTemplateException(
                            "Event '" + eventCode + "' in file '" + sourceName + "' must be a YAML map");
                }
                loadEvent(eventCode, eventDef, sourceName, loaded);
            }
        }

        if (requireAllEventCodes) {
            for (NotificationEventCode code : NotificationEventCode.values()) {
                if (!seenEventCodes.contains(code.name())) {
                    throw new NotificationTemplateException(
                            "Missing YAML template definition for NotificationEventCode." + code.name());
                }
            }
        }
        return List.copyOf(loaded);
    }

    private void loadEvent(String eventCode, Map<?, ?> eventDef, String sourceName, List<NotificationTemplate> out) {
        Object variantsObj = eventDef.get("variants");
        if (variantsObj != null) {
            if (!(variantsObj instanceof Map<?, ?> variantsMap) || variantsMap.isEmpty()) {
                throw new NotificationTemplateException(
                        "Event '" + eventCode + "' in '" + sourceName + "' has invalid or empty 'variants'");
            }
            Set<String> seenVariants = new HashSet<>();
            for (Map.Entry<?, ?> varEntry : variantsMap.entrySet()) {
                String variant = asNonBlankString(varEntry.getKey(), sourceName, "variant key for " + eventCode);
                if (!seenVariants.add(variant)) {
                    throw new NotificationTemplateException(
                            "Duplicate variant '" + variant + "' for event '" + eventCode + "' in '" + sourceName + "'");
                }
                if (!(varEntry.getValue() instanceof Map<?, ?> variantDef)) {
                    throw new NotificationTemplateException(
                            "Variant '" + variant + "' of '" + eventCode + "' in '" + sourceName + "' must be a YAML map");
                }
                out.add(parseTemplate(eventCode, variant, variantDef, sourceName));
            }
            return;
        }
        out.add(parseTemplate(eventCode, NotificationTemplate.DEFAULT_VARIANT, eventDef, sourceName));
    }

    private NotificationTemplate parseTemplate(String eventCode, String variant, Map<?, ?> def, String sourceName) {
        String ctx = "event '" + eventCode + "' [" + variant + "] in '" + sourceName + "'";
        NotificationType type = parseEnum(NotificationType.class, def.get("type"), "type", ctx);
        String referenceType = asNonBlankString(def.get("referenceType"), sourceName, "referenceType of " + ctx);
        TargetSource strategy = parseTargetSource(def.get("recipientStrategy"), ctx);

        if (strategy == TargetSource.PERSON && !eligibilityPolicy.supportsPersonTarget(type)) {
            throw new NotificationTemplateException(
                    "NotificationType." + type + " is unsupported with recipientStrategy=PERSON in " + ctx);
        }

        String title = asNonBlankString(def.get("title"), sourceName, "title of " + ctx);
        String body = asNonBlankString(def.get("body"), sourceName, "body of " + ctx);

        Set<String> requiredVars = parseStringSet(def.get("requiredVariables"), "requiredVariables", ctx);
        Set<String> optionalVars = parseStringSet(def.get("optionalVariables"), "optionalVariables", ctx);
        ensureDisjoint(requiredVars, optionalVars, "variables", ctx);

        Set<String> declaredVars = new HashSet<>(requiredVars);
        declaredVars.addAll(optionalVars);
        validatePlaceholders(title, "title", declaredVars, ctx);
        validatePlaceholders(body, "body", declaredVars, ctx);

        PayloadSpec payloadSpec = parsePayloadSpec(def.get("payload"), ctx);

        return new NotificationTemplate(
                eventCode,
                variant,
                sourceName,
                type,
                referenceType,
                strategy,
                title,
                body,
                requiredVars,
                optionalVars,
                payloadSpec
        );
    }

    private PayloadSpec parsePayloadSpec(Object payloadObj, String ctx) {
        if (payloadObj == null) {
            return new PayloadSpec(PayloadMode.OBJECT, Set.of(), Set.of());
        }
        if (!(payloadObj instanceof Map<?, ?> payloadMap)) {
            throw new NotificationTemplateException("'payload' must be a map in " + ctx);
        }
        PayloadMode mode = payloadMap.get("mode") == null
                ? PayloadMode.OBJECT
                : parseEnum(PayloadMode.class, payloadMap.get("mode"), "payload.mode", ctx);
        Set<String> required = parseStringSet(payloadMap.get("required"), "payload.required", ctx);
        Set<String> optional = parseStringSet(payloadMap.get("optional"), "payload.optional", ctx);
        ensureDisjoint(required, optional, "payload fields", ctx);
        return new PayloadSpec(mode, required, optional);
    }

    private void validatePlaceholders(String text, String fieldName, Set<String> declaredVars, String ctx) {
        String stripped = renderer.stripValidPlaceholders(text);
        if (stripped.contains("{{") || stripped.contains("}}")) {
            throw new NotificationTemplateException(
                    "Malformed placeholder in " + fieldName + " of " + ctx);
        }
        for (String placeholder : renderer.extractPlaceholders(text)) {
            if (!declaredVars.contains(placeholder)) {
                throw new NotificationTemplateException(
                        "Undeclared placeholder '{{" + placeholder + "}}' in " + fieldName + " of " + ctx);
            }
        }
    }

    private void ensureDisjoint(Set<String> a, Set<String> b, String label, String ctx) {
        for (String item : a) {
            if (b.contains(item)) {
                throw new NotificationTemplateException(
                        "Overlapping " + label + " '" + item + "' between required and optional in " + ctx);
            }
        }
    }

    private void validateEventCode(String eventCode, String sourceName) {
        try {
            NotificationEventCode.valueOf(eventCode);
        } catch (IllegalArgumentException e) {
            throw new NotificationTemplateException(
                    "Unknown NotificationEventCode '" + eventCode + "' in '" + sourceName + "'", e);
        }
    }

    private TargetSource parseTargetSource(Object raw, String ctx) {
        if (raw == null || raw.toString().isBlank()) {
            throw new NotificationTemplateException("Missing 'recipientStrategy' in " + ctx);
        }
        String normalized = raw.toString().trim();
        if ("USER".equals(normalized)) {
            return TargetSource.DIRECT_USER;
        }
        return parseEnum(TargetSource.class, normalized, "recipientStrategy", ctx);
    }

    private <E extends Enum<E>> E parseEnum(Class<E> enumType, Object raw, String field, String ctx) {
        if (raw == null || raw.toString().isBlank()) {
            throw new NotificationTemplateException("Missing '" + field + "' in " + ctx);
        }
        try {
            return Enum.valueOf(enumType, raw.toString().trim());
        } catch (IllegalArgumentException e) {
            throw new NotificationTemplateException(
                    "Invalid " + enumType.getSimpleName() + " '" + raw + "' for '" + field + "' in " + ctx, e);
        }
    }

    private Set<String> parseStringSet(Object raw, String field, String ctx) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new NotificationTemplateException("'" + field + "' must be a list in " + ctx);
        }
        Set<String> result = new LinkedHashSet<>();
        for (Object item : list) {
            if (item == null || item.toString().isBlank()) {
                throw new NotificationTemplateException("Blank entry in '" + field + "' in " + ctx);
            }
            if (!result.add(item.toString().trim())) {
                throw new NotificationTemplateException(
                        "Duplicate entry '" + item + "' in '" + field + "' in " + ctx);
            }
        }
        return Set.copyOf(result);
    }

    private String asNonBlankString(Object raw, String sourceName, String label) {
        if (raw == null || raw.toString().isBlank()) {
            throw new NotificationTemplateException("Missing or blank " + label + " in '" + sourceName + "'");
        }
        return raw.toString().trim();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseYaml(Resource resource, String sourceName) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(options));
        try (InputStream is = resource.getInputStream()) {
            Object loaded = yaml.load(is);
            if (!(loaded instanceof Map<?, ?> rawMap)) {
                throw new NotificationTemplateException("Root of '" + sourceName + "' must be a YAML map");
            }
            return (Map<String, Object>) rawMap;
        } catch (YAMLException e) {
            throw new NotificationTemplateException("Invalid YAML syntax or duplicate key in '" + sourceName + "'", e);
        } catch (IOException e) {
            throw new NotificationTemplateException("Cannot read YAML file '" + sourceName + "'", e);
        }
    }
}
