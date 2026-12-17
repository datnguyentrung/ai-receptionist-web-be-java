package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository.Claimed;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.repository.Security.AuthSessionRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementPushPlanner.UserPush;
import com.dat.ai_receptionist_web.service.Notification.FirebaseNotificationSender.PushResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Xử lý một lô push announcement của một tenant (tenant context do caller đặt):
 * claim (tx ngắn) → gửi FCM ngoài transaction → ghi kết quả (tx ngắn) → tổng hợp publish status.
 * Không bảo đảm exactly-once: nếu worker chết sau khi FCM nhận nhưng trước khi ghi DB, lease hết hạn và dòng được
 * gửi lại (tối đa attempt_limit lần). Payload mang notificationId để client khử trùng hiển thị.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AnnouncementDeliveryProcessor {
    /** Mã lỗi cho phép retry thủ công. Lỗi vĩnh viễn (INVALID_TOKEN, INVALID_PAYLOAD, ATTEMPTS_EXHAUSTED) thì không. */
    public static final Set<String> MANUAL_RETRYABLE = Set.of("TRANSIENT_EXHAUSTED", "CONFIG_ERROR");

    private final AnnouncementDeliveryRepository repository;
    private final AnnouncementPushPlanner planner;
    private final FirebaseNotificationSender sender;
    private final AuthSessionRepository authSessionRepository;
    private final NotificationRepository notificationRepository;
    private final PlatformTransactionManager transactionManager;
    private final AnnouncementProperties properties;

    private record Outcome(String status, String code) {
    }

    /** @return số dòng đã claim (0 = hàng đợi trống). */
    public int processBatch(UUID tenantId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        UUID token = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        List<Claimed> claimed = tx.execute(s -> repository.load(
                repository.claim(tenantId, token, now, now.plusSeconds(properties.getLeaseSeconds()),
                        properties.getWorkerBatchSize())));
        if (claimed == null || claimed.isEmpty()) return 0;

        Set<UUID> userIds = new LinkedHashSet<>();
        Set<UUID> notificationIds = new LinkedHashSet<>();
        claimed.forEach(c -> {
            userIds.add(c.userId());
            notificationIds.add(c.notificationId());
        });
        TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        Map<UUID, UserPush> plan = readTx.execute(s -> planner.plan(tenantId, userIds, now));
        Map<String, UUID> singleContext = readTx.execute(s -> repository.singleContextByNotificationUser(notificationIds, userIds));

        Map<Outcome, List<UUID>> finals = new LinkedHashMap<>();
        Map<LocalDateTime, Map<String, List<UUID>>> retries = new LinkedHashMap<>();
        Set<String> invalidTokens = new LinkedHashSet<>();

        for (Claimed c : claimed) {
            if (c.attemptCount() > c.attemptLimit()) {
                finals.computeIfAbsent(new Outcome("FAILED", "ATTEMPTS_EXHAUSTED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            UserPush push = plan.get(c.userId());
            if (push == null || !push.pushEnabled()) {
                finals.computeIfAbsent(new Outcome("SKIPPED", "PUSH_DISABLED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            if (push.tokens().isEmpty()) {
                finals.computeIfAbsent(new Outcome("SKIPPED", "NO_DEVICE"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            PushResult result = send(tenantId, c, push, singleContext.get(c.notificationId() + ":" + c.userId()));
            invalidTokens.addAll(result.invalidTokens());
            if (result.accepted() > 0) {
                finals.computeIfAbsent(new Outcome("ACCEPTED", null), k -> new ArrayList<>()).add(c.recipientId());
            } else if (result.configError()) {
                finals.computeIfAbsent(new Outcome("FAILED", "CONFIG_ERROR"), k -> new ArrayList<>()).add(c.recipientId());
            } else if (result.transientFailures() > 0) {
                if (c.attemptCount() >= c.attemptLimit()) {
                    finals.computeIfAbsent(new Outcome("FAILED", "TRANSIENT_EXHAUSTED"), k -> new ArrayList<>()).add(c.recipientId());
                } else {
                    LocalDateTime next = now.plusSeconds(backoffSeconds(c.attemptCount()));
                    retries.computeIfAbsent(next.withNano(0), k -> new LinkedHashMap<>())
                            .computeIfAbsent("TRANSIENT", k -> new ArrayList<>()).add(c.recipientId());
                }
            } else {
                String code = result.invalidTokens().isEmpty() ? "INVALID_PAYLOAD" : "INVALID_TOKEN";
                finals.computeIfAbsent(new Outcome("FAILED", code), k -> new ArrayList<>()).add(c.recipientId());
            }
        }

        LocalDateTime doneAt = LocalDateTime.now();
        tx.executeWithoutResult(s -> {
            finals.forEach((o, ids) -> repository.finish(ids, token, o.status(), o.code(), doneAt));
            retries.forEach((next, byCode) -> byCode.forEach((code, ids) -> repository.reschedule(ids, token, next, code)));
            if (!invalidTokens.isEmpty()) authSessionRepository.clearFcmTokens(invalidTokens);
            notificationIds.forEach(id -> refreshPublishStatus(id, doneAt));
        });
        log.info("[ANNOUNCEMENT_PUSH] tenantId={} claimed={} outcomes={} retries={}", tenantId, claimed.size(),
                finals.entrySet().stream().map(e -> e.getKey().status() + "/" + e.getKey().code() + "=" + e.getValue().size()).toList(),
                retries.values().stream().mapToInt(m -> m.values().stream().mapToInt(List::size).sum()).sum());
        return claimed.size();
    }

    private PushResult send(UUID tenantId, Claimed c, UserPush push, UUID singleContextPersonId) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("type", "ANNOUNCEMENT");
        data.put("notificationId", c.notificationId().toString());
        data.put("notificationRecipientId", c.recipientId().toString());
        data.put("recipientId", c.recipientId().toString());
        data.put("tenantId", tenantId.toString());
        data.put("urgent", String.valueOf("URGENT_ANNOUNCEMENT".equals(c.key())));
        data.put("title", c.title());
        data.put("body", c.body());
        if (singleContextPersonId != null) data.put("contextPersonId", singleContextPersonId.toString());
        if (c.payload() != null) data.put("payload", c.payload());
        try {
            return sender.sendAnnouncement(push.tokens(), c.title(), c.body(), data);
        } catch (RuntimeException ex) {
            log.warn("[ANNOUNCEMENT_PUSH] send failed recipientId={} errorType={}", c.recipientId(), ex.getClass().getSimpleName());
            return new PushResult(0, push.tokens().size(), 0, Set.of(), false);
        }
    }

    long backoffSeconds(int attemptCount) {
        long base = properties.getBackoffBaseSeconds();
        long seconds = base * (1L << Math.min(Math.max(attemptCount - 1, 0), 16));
        return Math.min(seconds, properties.getBackoffMaxSeconds());
    }

    /** Tổng hợp publish status từ delivery unit. SKIPPED không bị tính là lỗi. */
    public void refreshPublishStatus(UUID notificationId, LocalDateTime now) {
        Map<String, Long> counts = repository.statusCounts(notificationId);
        long pending = counts.getOrDefault("PENDING", 0L);
        long processing = counts.getOrDefault("PROCESSING", 0L);
        long failed = counts.getOrDefault("FAILED", 0L);
        long accepted = counts.getOrDefault("ACCEPTED", 0L);
        AnnouncementPublishStatus status;
        if (pending + processing > 0) {
            status = processing > 0 ? AnnouncementPublishStatus.PROCESSING : AnnouncementPublishStatus.QUEUED;
        } else if (failed > 0) {
            status = accepted > 0 ? AnnouncementPublishStatus.PARTIALLY_FAILED : AnnouncementPublishStatus.FAILED;
        } else {
            status = AnnouncementPublishStatus.COMPLETED;
        }
        Notification n = notificationRepository.findById(notificationId).orElse(null);
        if (n == null || n.getPublishStatus() == null) return;
        boolean terminal = status != AnnouncementPublishStatus.QUEUED && status != AnnouncementPublishStatus.PROCESSING;
        n.setPublishStatus(status);
        n.setPublishCompletedAt(terminal ? now : null);
    }
}
