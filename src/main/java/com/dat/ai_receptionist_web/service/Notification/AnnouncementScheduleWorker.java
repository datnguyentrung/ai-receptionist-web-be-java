package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementScheduleRepository;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/** Quét định kỳ các lịch đến hạn trên TenantJobRunner (cùng cơ chế với các scheduler khác); an toàn đa instance. */
@Component
@RequiredArgsConstructor
public class AnnouncementScheduleWorker {
    private final TenantJobRunner tenantJobRunner;
    private final ScheduledAnnouncementService service;
    private final AnnouncementScheduleRepository repository;
    private final AnnouncementProperties properties;
    private final PlatformTransactionManager transactionManager;

    @Scheduled(fixedDelayString = "${app.announcement.scheduled.poll-delay-ms:30000}",
            initialDelayString = "${app.announcement.scheduled.poll-delay-ms:30000}")
    public void poll() {
        if (!properties.getScheduled().isEnabled()) {
            // Cờ tắt: không gửi, nhưng vẫn hết hạn các lịch cũ để không tồn hàng rồi bắn muộn khi bật lại.
            tenantJobRunner.runForAllActiveTenants("announcement-scheduled-expire", service::expireStale);
            return;
        }
        tenantJobRunner.runForAllActiveTenants("announcement-scheduled", tenantId -> {
            boolean due = new TransactionTemplate(transactionManager).execute(
                    s -> repository.hasDue(tenantId, LocalDateTime.now(AnnouncementService.ZONE)));
            if (due) service.runDue(tenantId);
        });
    }
}
