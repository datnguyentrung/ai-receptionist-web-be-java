package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository.Claimed;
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
    private final PlatformTransactionManager transactionManager;
    private final AnnouncementProperties properties;

    private record Outcome(String status, String code) {}

    private record Batch(List<Claimed> recipients, Set<UUID> announcementIds, Map<UUID, UserPush> plan,
                         Map<String, UUID> singleContext) {}

    /** @return số dòng đã claim (0 = hàng đợi trống). */
    public int processBatch(UUID tenantId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        UUID token = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        Batch batch = tx.execute(s -> claimBatch(tenantId, token, now));
        if (batch == null || batch.recipients().isEmpty()) return 0;

        LocalDateTime stopSendingAt = now.plusSeconds(properties.getLeaseSeconds() - properties.getLeaseSendReserveSeconds());
        List<UUID> deferred = new ArrayList<>();
        Map<Outcome, List<UUID>> finals = new LinkedHashMap<>();
        Map<LocalDateTime, Map<String, List<UUID>>> retries = new LinkedHashMap<>();
        Set<String> invalidTokens = new LinkedHashSet<>();

        Map<UUID, long[]> revokedCache = new HashMap<>();
        for (Claimed c : batch.recipients()) {
            if (c.attemptCount() > c.attemptLimit()) {
                finals.computeIfAbsent(new Outcome("FAILED", "ATTEMPTS_EXHAUSTED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            if (c.revoked()) { // race: thu hồi giữa lúc claim và gửi ⇒ không gửi
                finals.computeIfAbsent(new Outcome("SKIPPED", "ANNOUNCEMENT_REVOKED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            if (c.remindPending() && !c.accountUnread()) { // nhắc: người dùng đã đọc trong lúc chờ ⇒ không gửi
                finals.computeIfAbsent(new Outcome("SKIPPED", "ALREADY_READ"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            UserPush push = batch.plan().get(c.userId());
            if (push == null || (c.announcement() && !push.pushEnabled())) {
                finals.computeIfAbsent(new Outcome("SKIPPED", "PUSH_DISABLED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            if (push.tokens().isEmpty()) {
                finals.computeIfAbsent(new Outcome("SKIPPED", "NO_DEVICE"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            if (!LocalDateTime.now().isBefore(stopSendingAt)) {
                deferred.add(c.recipientId());
                continue;
            }
            if (isRevokedNow(tx, c.notificationId(), revokedCache)) { // thu hồi SAU khi load: chặn ngay trước FCM
                finals.computeIfAbsent(new Outcome("SKIPPED", "ANNOUNCEMENT_REVOKED"), k -> new ArrayList<>()).add(c.recipientId());
                continue;
            }
            PushResult result = send(tenantId, c, push, batch.singleContext().get(c.notificationId() + ":" + c.userId()));
            invalidTokens.addAll(result.invalidTokens());
            if (result.accepted() > 0) {
                finals.computeIfAbsent(new Outcome("ACCEPTED", null), k -> new ArrayList<>()).add(c.recipientId());
            } else if (result.configError()) {
                finals.computeIfAbsent(new Outcome("FAILED", "CONFIG_ERROR"), k -> new ArrayList<>()).add(c.recipientId());
            } else if (result.transientFailures() > 0) {
                if (c.attemptCount() >= c.attemptLimit()) {
                    finals.computeIfAbsent(new Outcome("FAILED", "TRANSIENT_EXHAUSTED"), k -> new ArrayList<>()).add(c.recipientId());
                } else {
                    LocalDateTime next = LocalDateTime.now().plusSeconds(backoffSeconds(c.attemptCount()));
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
            List<Notification> announcements = repository.lockAnnouncements(batch.announcementIds());
            finals.forEach((o, ids) -> repository.finish(ids, token, o.status(), o.code(), doneAt));
            retries.forEach((next, byCode) -> byCode.forEach((code, ids) -> repository.reschedule(ids, token, next, code)));
            if (!deferred.isEmpty()) repository.releaseUnsent(deferred, token);
            Map<UUID, Map<String, Long>> counts = repository.statusCounts(batch.announcementIds());
            announcements.forEach(n -> refreshPublishStatus(n,
                    counts.getOrDefault(n.getNotificationId(), Map.of()), doneAt));
        });
        if (!invalidTokens.isEmpty()) {
            try {
                tx.executeWithoutResult(s -> authSessionRepository.clearFcmTokens(tenantId, invalidTokens));
            } catch (RuntimeException ex) {
                log.warn("Could not clear rejected FCM tokens for tenant {}", tenantId, ex);
            }
        }
        log.info("[ANNOUNCEMENT_PUSH] tenantId={} claimed={} outcomes={} retries={}", tenantId, batch.recipients().size(),
                finals.entrySet().stream().map(e -> e.getKey().status() + "/" + e.getKey().code() + "=" + e.getValue().size()).toList(),
                retries.values().stream().mapToInt(m -> m.values().stream().mapToInt(List::size).sum()).sum());
        return batch.recipients().size();
    }

    static final long REVOKE_RECHECK_NANOS = 2_000_000_000L;

    /**
     * Kiểm tra lại revoked_at trong DB ngay trước mỗi lần gửi (cache ≤2 giây theo announcement; đã thu hồi thì giữ
     * nguyên). Cache lưu [checkedAtNanos, revoked(0/1)].
     */
    private boolean isRevokedNow(TransactionTemplate tx, UUID notificationId, Map<UUID, long[]> cache) {
        long now = System.nanoTime();
        long[] entry = cache.get(notificationId);
        if (entry != null && (entry[1] == 1 || now - entry[0] < REVOKE_RECHECK_NANOS)) {
            return entry[1] == 1;
        }
        boolean revoked = Boolean.TRUE.equals(tx.execute(s -> repository.revokedNotificationIds(List.of(notificationId))
                .contains(notificationId)));
        cache.put(notificationId, new long[]{now, revoked ? 1 : 0});
        return revoked;
    }

    private Batch claimBatch(UUID tenantId, UUID token, LocalDateTime now) {
        List<UUID> ids = repository.claim(tenantId, token, now, now.plusSeconds(properties.getLeaseSeconds()),
                properties.getWorkerBatchSize(), properties.isWorkerEnabled());
        if (ids.isEmpty()) return new Batch(List.of(), Set.of(), Map.of(), Map.of());
        List<Claimed> recipients = repository.load(ids);
        Set<UUID> userIds = new LinkedHashSet<>();
        Set<UUID> announcementIds = new LinkedHashSet<>();
        Set<UUID> announcementUsers = new LinkedHashSet<>();
        recipients.forEach(recipient -> {
            if (recipient.attemptCount() <= recipient.attemptLimit()) userIds.add(recipient.userId());
            if (recipient.announcement()) {
                announcementIds.add(recipient.notificationId());
                announcementUsers.add(recipient.userId());
            }
        });
        Map<UUID, UserPush> plan = planner.plan(tenantId, userIds, announcementUsers, now);
        Map<String, UUID> contexts = announcementIds.isEmpty() ? Map.of()
                : repository.singleContextByNotificationUser(announcementIds, announcementUsers);
        return new Batch(recipients, announcementIds, plan, contexts);
    }

    private PushResult send(UUID tenantId, Claimed c, UserPush push, UUID singleContextPersonId) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("notificationId", c.notificationId().toString());
        data.put("notificationRecipientId", c.recipientId().toString());
        UUID contextPersonId = c.contextPersonId();
        if (c.announcement()) {
            data.put("type", "ANNOUNCEMENT");
            data.put("recipientId", c.recipientId().toString());
            data.put("tenantId", tenantId.toString());
            data.put("urgent", String.valueOf("URGENT_ANNOUNCEMENT".equals(c.key())));
            if (c.remindPending()) data.put("reminder", "true");
            contextPersonId = singleContextPersonId;
        }
        data.put("title", c.title());
        data.put("body", c.body());
        if (contextPersonId != null) data.put("contextPersonId", contextPersonId.toString());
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
    static void refreshPublishStatus(Notification n, Map<String, Long> counts, LocalDateTime now) {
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
        boolean terminal = status != AnnouncementPublishStatus.QUEUED && status != AnnouncementPublishStatus.PROCESSING;
        if (n.getPublishStatus() != status || (terminal && n.getPublishCompletedAt() == null)) {
            n.setPublishStatus(status);
            n.setPublishCompletedAt(terminal ? now : null);
        }
    }
}
