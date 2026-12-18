package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.service.Notification.NotificationPolicyService;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplateRenderer.RenderedText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationEngine {
    private final NotificationRegistry registry;
    private final NotificationTemplateRenderer renderer;
    private final NotificationPayloadBuilder payloadBuilder;
    private final ProjectionOutboxService outbox;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private NotificationPolicyService policyService;

    public void publish(NotificationCommand command) {
        Objects.requireNonNull(command, "NotificationCommand must not be null");
        if (command.referenceId() == null || command.referenceId().isBlank()) {
            throw new IllegalArgumentException("Notification referenceId must not be blank");
        }
        NotificationRecipients recipients = Objects.requireNonNull(
                command.recipients(), "NotificationRecipients must not be null");
        if (recipients.isEmpty()) {
            throw new IllegalArgumentException("NotificationRecipients must not be empty");
        }

        NotificationTemplate template = registry.get(command.eventCode(), command.variant());
        if (recipients.strategy() != template.recipientStrategy()) {
            throw new IllegalArgumentException("Recipient strategy mismatch for event "
                    + template.eventCode() + " [" + template.variant() + "]: expected "
                    + template.recipientStrategy() + " but got " + recipients.strategy());
        }

        UUID tenantId = TenantContext.requireTenantId();
        if (policyService != null && !policyService.isTenantEnabled(tenantId, template.eventCode())) {
            log.debug("[NOTIFICATION_TRACE] Skipped disabled notificationKey={} tenantId={}",
                    template.eventCode(), tenantId);
            return;
        }

        RenderedText rendered = renderer.render(template, command.variables());
        String payload = payloadBuilder.build(template, command.payloadFields(), command.arrayPayload());

        String occurrenceKey = command.occurrenceKey();
        if (occurrenceKey == null || occurrenceKey.isBlank()) {
            occurrenceKey = "outbox:" + UUID.randomUUID();
        }
        NotificationDTO.CreateRequest request = new NotificationDTO.CreateRequest(
                rendered.title(),
                rendered.body(),
                template.notificationType(),
                template.referenceType(),
                command.referenceId(),
                payload,
                recipients.userIds().isEmpty() ? null : recipients.userIds(),
                recipients.personIds().isEmpty() ? null : recipients.personIds(),
                recipients.roleCodes().isEmpty() ? null : recipients.roleCodes(),
                recipients.permissionCodes().isEmpty() ? null : recipients.permissionCodes(),
                template.eventCode(),
                occurrenceKey
        );

        try {
            outbox.enqueueNotification(objectMapper.writeValueAsString(request));
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Cannot serialize notification command", ex);
        }
    }

    /** Nội dung đã render từ YAML template, dùng cho luồng publish bền vững đồng bộ (Manual Announcement). */
    public record PreparedNotification(String title, String body,
                                       com.dat.ai_receptionist_web.enums.Notification.NotificationType type,
                                       String referenceType, String referenceId, String payload,
                                       String notificationKey, String occurrenceKey) {
    }

    /**
     * Render template + payload + kiểm tra tenant policy nhưng KHÔNG lưu và KHÔNG gửi.
     * Dành cho caller đã resolve người nhận có cấu trúc (userId + contextPersonId) và cần lưu đồng bộ trong
     * transaction của mình để trả kết quả bền vững (không fire-and-forget sau commit).
     *
     * @return empty khi tenant đã tắt event này.
     */
    public java.util.Optional<PreparedNotification> prepare(NotificationCommand command) {
        Objects.requireNonNull(command, "NotificationCommand must not be null");
        if (command.referenceId() == null || command.referenceId().isBlank()) {
            throw new IllegalArgumentException("Notification referenceId must not be blank");
        }
        NotificationRecipients recipients = Objects.requireNonNull(
                command.recipients(), "NotificationRecipients must not be null");
        NotificationTemplate template = registry.get(command.eventCode(), command.variant());
        if (recipients.strategy() != template.recipientStrategy()) {
            throw new IllegalArgumentException("Recipient strategy mismatch for event "
                    + template.eventCode() + " [" + template.variant() + "]");
        }
        UUID tenantId = TenantContext.requireTenantId();
        if (policyService != null && !policyService.isTenantEnabled(tenantId, template.eventCode())) {
            return java.util.Optional.empty();
        }
        RenderedText rendered = renderer.render(template, command.variables());
        String payload = payloadBuilder.build(template, command.payloadFields(), command.arrayPayload());
        return java.util.Optional.of(new PreparedNotification(rendered.title(), rendered.body(), template.notificationType(),
                template.referenceType(), command.referenceId(), payload, template.eventCode(), command.occurrenceKey()));
    }

}
