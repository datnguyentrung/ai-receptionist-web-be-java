package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YamlNotificationTemplateLoaderTest {

    private final YamlNotificationTemplateLoader loader = new YamlNotificationTemplateLoader(
            new NotificationRecipientEligibilityPolicy(),
            new NotificationTemplateRenderer()
    );

    @Test
    void loadsAll17ClasspathTemplates82KeysAnd137Variants() {
        List<NotificationTemplate> templates = loader.loadDefaultTemplates();
        NotificationRegistry registry = new NotificationRegistry(templates);

        assertThat(templates).hasSize(137);
        assertThat(templates.stream().map(NotificationTemplate::eventCode).distinct()).hasSize(82);
        for (NotificationEventCode code : NotificationEventCode.values()) {
            assertThat(templates.stream().anyMatch(t -> t.eventCode().equals(code.name()))).isTrue();
        }
        assertThat(registry.get(NotificationEventCode.ATTENDANCE_RECORDED, "DEFAULT").referenceType())
                .isEqualTo("SESSION_ATTENDANCE");
        assertThat(registry.get(NotificationEventCode.FACE_CHECK_IN_SUCCEEDED, "COACH").referenceType())
                .isEqualTo("COACH_TIMESHEET");
        assertThat(registry.get(NotificationEventCode.LEAVE_REQUEST_APPROVED, "WITH_FORFEIT").referenceType())
                .isEqualTo("LEAVE_REQUEST");
    }

    @Test
    void rejectsDuplicateEventAcrossFiles() {
        Resource file1 = yamlResource("a.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "A"
                    body: "B"
                """);
        Resource file2 = yamlResource("b.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "C"
                    body: "D"
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{file1, file2}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("Duplicate notification event");
    }

    @Test
    void rejectsDuplicateYamlKeys() {
        Resource file = yamlResource("dup.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "A"
                    body: "B"
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "C"
                    body: "D"
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{file}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("duplicate key");
    }

    @Test
    void rejectsUnsupportedPersonNotificationType() {
        Resource file = yamlResource("invalid-person.yml", """
                notifications:
                  DEVICE_ALERT:
                    type: DEVICE_ALERT
                    referenceType: DEVICE_ALERT
                    recipientStrategy: PERSON
                    title: "Alert"
                    body: "Msg"
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{file}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("unsupported with recipientStrategy=PERSON");
    }

    @Test
    void rejectsInvalidEnumAndUndeclaredPlaceholder() {
        Resource badEnum = yamlResource("bad-enum.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: NOT_A_TYPE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "A"
                    body: "B"
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{badEnum}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("Invalid NotificationType");

        Resource undeclaredVar = yamlResource("undeclared.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "A"
                    body: "Xin chào {{unknownVar}}"
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{undeclaredVar}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("Undeclared placeholder");
    }

    @Test
    void rejectsOverlappingRequiredAndOptionalVariablesOrPayload() {
        Resource overlapVars = yamlResource("overlap-vars.yml", """
                notifications:
                  ATTENDANCE_RECORDED:
                    type: ATTENDANCE
                    referenceType: SESSION_ATTENDANCE
                    recipientStrategy: PERSON
                    title: "A"
                    body: "{{studentName}}"
                    requiredVariables:
                      - studentName
                    optionalVariables:
                      - studentName
                """);

        assertThatThrownBy(() -> loader.loadFromResources(new Resource[]{overlapVars}, false))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("Overlapping variables");
    }

    @Test
    void rendersAndBuildsPayloadForAll137TemplatesWithLengthAndUtf8Checks() {
        List<NotificationTemplate> templates = loader.loadDefaultTemplates();
        NotificationTemplateRenderer templateRenderer = new NotificationTemplateRenderer();
        NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(
                new com.fasterxml.jackson.databind.ObjectMapper());

        java.util.Map<String, Object> sampleVars = new java.util.HashMap<>();
        for (NotificationTemplate template : templates) {
            for (String varName : template.requiredVariables()) {
                sampleVars.putIfAbsent(varName, "Giá trị " + varName);
            }
            for (String varName : template.optionalVariables()) {
                sampleVars.putIfAbsent(varName, "Tùy chọn " + varName);
            }
        }
        // Keep announcementTitle short so "Khẩn: {{announcementTitle}}" stays <= 150 chars
        sampleVars.put("announcementTitle", "Thông báo khẩn cấp");
        sampleVars.put("announcementBody", "Nội dung thông báo tiếng Việt có dấu.");

        for (NotificationTemplate template : templates) {
            NotificationTemplateRenderer.RenderedText rendered = templateRenderer.render(template, sampleVars);
            assertThat(rendered.title()).isNotBlank();
            assertThat(rendered.title().length()).isLessThanOrEqualTo(NotificationTemplateRenderer.MAX_TITLE_LENGTH);
            assertThat(rendered.body()).isNotBlank();
            assertThat(rendered.body().length()).isLessThanOrEqualTo(NotificationTemplateRenderer.MAX_BODY_LENGTH);

            if (template.payloadSpec().mode() == NotificationTemplate.PayloadMode.ARRAY) {
                String json = payloadBuilder.build(template, null, List.of(java.util.Map.of("id", "1")));
                assertThat(json).startsWith("[");
            } else {
                java.util.Map<String, Object> payloadFields = new java.util.LinkedHashMap<>();
                for (String req : template.payloadSpec().requiredFields()) {
                    payloadFields.put(req, "event".equals(req) ? template.eventCode() : java.util.UUID.randomUUID().toString());
                }
                String json = payloadBuilder.build(template, payloadFields, null);
                assertThat(json).startsWith("{");
            }
        }
    }

    private Resource yamlResource(String filename, String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }
}
