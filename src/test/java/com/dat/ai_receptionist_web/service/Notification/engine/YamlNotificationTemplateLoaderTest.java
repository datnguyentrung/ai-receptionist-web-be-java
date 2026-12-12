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
    void loadsAllClasspathTemplatesAndBuildsRegistry() {
        List<NotificationTemplate> templates = loader.loadDefaultTemplates();
        NotificationRegistry registry = new NotificationRegistry(templates);

        assertThat(templates).isNotEmpty();
        for (NotificationEventCode code : NotificationEventCode.values()) {
            if (code == NotificationEventCode.FACE_CHECK_IN_SUCCEEDED) {
                assertThat(registry.get(code, "STUDENT").referenceType()).isEqualTo("SESSION_ATTENDANCE");
                assertThat(registry.get(code, "COACH").referenceType()).isEqualTo("COACH_TIMESHEET");
            } else if (code == NotificationEventCode.LEAVE_REQUEST_APPROVED) {
                assertThat(registry.get(code, "WITH_MAKEUP").referenceType()).isEqualTo("LEAVE_REQUEST");
                assertThat(registry.get(code, "WITHOUT_MAKEUP").referenceType()).isEqualTo("LEAVE_REQUEST");
            } else if (code == NotificationEventCode.LEAVE_REQUEST_REJECTED) {
                assertThat(registry.get(code, "WITH_NOTE").referenceType()).isEqualTo("LEAVE_REQUEST");
                assertThat(registry.get(code, "WITHOUT_NOTE").referenceType()).isEqualTo("LEAVE_REQUEST");
            } else {
                assertThat(registry.get(code)).isNotNull();
            }
        }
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

    private Resource yamlResource(String filename, String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }
}
