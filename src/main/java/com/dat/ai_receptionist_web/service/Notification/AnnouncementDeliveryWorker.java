package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Poller của durable push queue (PostgreSQL). Chạy an toàn trên nhiều instance nhờ FOR UPDATE SKIP LOCKED + lease.
 * Sau restart, các dòng PENDING/PROCESSING-hết-lease tự được nhặt lại ở lần poll kế tiếp.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AnnouncementDeliveryWorker {
    private static final int MAX_BATCHES_PER_TENANT_PER_POLL = 10;

    private final TenantJobRunner tenantJobRunner;
    private final AnnouncementDeliveryProcessor processor;
    private final AnnouncementProperties properties;

    @Scheduled(fixedDelayString = "${app.announcement.worker-poll-delay-ms:5000}")
    public void poll() {
        if (!properties.isWorkerEnabled()) return;
        tenantJobRunner.runForAllActiveTenants("announcement-push", this::drain);
    }

    void drain(UUID tenantId) {
        for (int i = 0; i < MAX_BATCHES_PER_TENANT_PER_POLL; i++) {
            if (processor.processBatch(tenantId) < properties.getWorkerBatchSize()) return;
        }
    }
}
