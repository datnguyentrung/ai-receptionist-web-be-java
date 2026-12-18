package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.config.RabbitMQConfig;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/** Consumes wake signals and recovers durable rows when a signal is lost or a lease expires. */
@Component
@RequiredArgsConstructor
public class AnnouncementDeliveryWorker {
    private final AnnouncementDeliveryRepository repository;
    private final TenantJobRunner tenantJobRunner;
    private final ProjectionOutboxWorker projectionWorker;
    private final AnnouncementDeliveryProcessor processor;
    private final AnnouncementProperties properties;

    @Scheduled(fixedDelayString = "${app.announcement.worker-poll-delay-ms:60000}",
            initialDelayString = "${app.announcement.worker-poll-delay-ms:60000}")
    public void poll() {
        tenantJobRunner.runForAllActiveTenants("notification-push-recovery", tenantId -> {
            if (repository.hasDueRows(tenantId, LocalDateTime.now(), properties.isWorkerEnabled())) drain(tenantId);
        });
    }

    @RabbitListener(queues = RabbitMQConfig.NOTIFICATION_WAKE_QUEUE)
    public void wake(String message) {
        if (message.startsWith(NotificationDeliveryService.PROJECTION_PREFIX)) {
            UUID tenantId = UUID.fromString(message.substring(NotificationDeliveryService.PROJECTION_PREFIX.length()));
            TenantContext.runWithTenant(tenantId, () -> projectionWorker.processSignaledBatch(tenantId));
        } else {
            UUID tenantId = UUID.fromString(message);
            TenantContext.runWithTenant(tenantId, () -> drain(tenantId));
        }
    }

    void drain(UUID tenantId) {
        for (int i = 0; i < properties.getWorkerMaxBatches(); i++) {
            if (processor.processBatch(tenantId) < properties.getWorkerBatchSize()) return;
        }
    }
}
