package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.service.Notification.NotificationService;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplateRenderer.RenderedText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
    private final TransactionAfterCommitExecutor afterCommitExecutor;
    private final NotificationService notificationService;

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

        RenderedText rendered = renderer.render(template, command.variables());
        String payload = payloadBuilder.build(template, command.payloadFields(), command.arrayPayload());

        NotificationDTO.CreateRequest request = new NotificationDTO.CreateRequest(
                rendered.title(),
                rendered.body(),
                template.notificationType(),
                template.referenceType(),
                command.referenceId(),
                payload,
                recipients.userIds().isEmpty() ? null : recipients.userIds(),
                recipients.personIds().isEmpty() ? null : recipients.personIds(),
                recipients.roleCodes().isEmpty() ? null : recipients.roleCodes()
        );

        UUID tenantId = TenantContext.requireTenantId();
        afterCommitExecutor.afterCommit(() -> executeAfterCommit(tenantId, template.eventCode(), request));
    }

    private void executeAfterCommit(UUID tenantId, String eventCode, NotificationDTO.CreateRequest request) {
        try {
            TenantContext.runWithTenant(tenantId, () -> notificationService.createIfHasRecipients(request));
        } catch (Exception ex) {
            log.error("[NOTIFICATION_TRACE] Failed to persist notification after commit event={} tenantId={} referenceType={} referenceId={}",
                    eventCode, tenantId, request.referenceType(), request.referenceId(), ex);
        }
    }
}
