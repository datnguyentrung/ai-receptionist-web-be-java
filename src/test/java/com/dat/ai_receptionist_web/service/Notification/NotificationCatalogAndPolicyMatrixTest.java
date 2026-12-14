package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.repository.Notification.NotificationReminderStateRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationCatalogAndPolicyMatrixTest {

    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
    private final YamlNotificationTemplateLoader loader =
            new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer);
    private final NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(new ObjectMapper());

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void all82KeysAnd137Templates_renderValidUtf8AndBuildValidPayload() {
        List<NotificationTemplate> templates = loader.loadDefaultTemplates();
        NotificationRegistry registry = new NotificationRegistry(templates);

        assertThat(templates).hasSize(137);
        assertThat(NotificationType.values()).hasSize(14);
        for (NotificationEventCode code : NotificationEventCode.values()) {
            assertThat(templates.stream().anyMatch(t -> t.eventCode().equals(code.name()))).isTrue();
        }

        for (NotificationTemplate template : templates) {
            NotificationTemplate resolved = registry.get(
                    NotificationEventCode.valueOf(template.eventCode()), template.variant());
            assertThat(resolved).isNotNull();

            Map<String, Object> vars = new LinkedHashMap<>();
            for (String req : template.requiredVariables()) {
                vars.put(req, "Giá trị " + req);
            }
            var rendered = renderer.render(template, vars);
            assertThat(rendered.title()).isNotBlank();
            assertThat(rendered.title().length()).isLessThanOrEqualTo(NotificationTemplateRenderer.MAX_TITLE_LENGTH);
            assertThat(rendered.body()).isNotNull();
            assertThat(rendered.body().length()).isLessThanOrEqualTo(NotificationTemplateRenderer.MAX_BODY_LENGTH);
            assertThat(rendered.title()).doesNotContain("{{");
            assertThat(rendered.body()).doesNotContain("{{");

            Map<String, Object> payloadFields = new LinkedHashMap<>();
            for (String reqField : template.payloadSpec().requiredFields()) {
                if (!"event".equals(reqField)) {
                    payloadFields.put(reqField, UUID.randomUUID().toString());
                }
            }
            List<?> arrayPayload = template.payloadSpec().mode() == NotificationTemplate.PayloadMode.ARRAY
                    ? List.of(Map.of("courseId", UUID.randomUUID().toString()))
                    : null;
            String json = payloadBuilder.build(template, payloadFields, arrayPayload);
            if (template.payloadSpec().mode() == NotificationTemplate.PayloadMode.ARRAY) {
                assertThat(json).startsWith("[");
            } else if (template.payloadSpec().requiredFields().contains("event")) {
                assertThat(json).contains(template.eventCode());
            } else {
                assertThat(json).startsWith("{");
            }

            if (!template.requiredVariables().isEmpty()) {
                assertThatThrownBy(() -> renderer.render(template, Map.of()))
                        .isInstanceOf(NotificationTemplateException.class);
            }
        }
    }

    @Test
    void scheduleCoordinator_enforcesCooldownStopConditionAndTenantDisable() {
        UUID tenantId = UUID.randomUUID();
        UUID entityId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        NotificationEngine engine = mock(NotificationEngine.class);
        NotificationPolicyService policyService = mock(NotificationPolicyService.class);
        NotificationReminderStateRepository stateRepo = mock(NotificationReminderStateRepository.class);
        Clock fixedClock = Clock.fixed(
                LocalDateTime.of(2026, 6, 15, 10, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(),
                ZoneId.of("Asia/Ho_Chi_Minh"));
        NotificationScheduleCoordinator coordinator = new NotificationScheduleCoordinator(
                engine, policyService, stateRepo, new ObjectMapper(), fixedClock);

        when(policyService.isTenantEnabled(tenantId, NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE.name())).thenReturn(true);
        NotificationReminderState existing = NotificationReminderState.builder()
                .notificationKey(NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE.name())
                .businessEntityId(entityId)
                .reminderCount(1)
                .lastSentAt(LocalDateTime.of(2026, 6, 15, 9, 50))
                .nextDueAt(LocalDateTime.of(2026, 6, 15, 10, 5))
                .stopped(false)
                .build();
        when(stateRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(
                tenantId, NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE.name(), entityId))
                .thenReturn(Optional.of(existing));

        boolean sentWithinCooldown = coordinator.fireRepeated(
                NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE,
                entityId,
                Duration.ofMinutes(15),
                () -> new GenericNotificationCommand(
                        NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE,
                        "LEAVE",
                        entityId.toString(),
                        NotificationRecipients.permissions("LEAVE_REQUEST_REVIEW"),
                        Map.of("studentName", "A", "leaveLabel", "10:00"),
                        Map.of("leaveRequestId", entityId, "personId", entityId, "classSessionId", entityId),
                        null));
        assertThat(sentWithinCooldown).isFalse();
        verify(engine, never()).publish(any());

        coordinator.stopReminder(NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE, entityId);
        assertThat(existing.isStopped()).isTrue();
        verify(stateRepo).save(existing);

        when(policyService.isTenantEnabled(tenantId, NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE.name())).thenReturn(false);
        assertThat(coordinator.fireOnce(
                NotificationEventCode.LEAVE_REQUEST_REVIEW_OVERDUE,
                entityId,
                () -> null)).isFalse();
    }
}
