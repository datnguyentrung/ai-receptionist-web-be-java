package com.dat.ai_receptionist_web.repository.Notification;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.*;

/** Durable queue trên PostgreSQL cho push announcement: claim an toàn đa instance + cập nhật kết quả theo lô. */
@Repository
public class AnnouncementDeliveryRepository {
    @PersistenceContext
    private EntityManager em;

    public record Claimed(UUID recipientId, UUID notificationId, UUID userId, int attemptCount, int attemptLimit,
                          String title, String body, String payload, String key) {
    }

    /**
     * Claim atomically (FOR UPDATE SKIP LOCKED): PENDING đến hạn, hoặc PROCESSING đã quá lease (worker chết).
     * attempt_count tăng lúc claim nên một dòng làm chết worker liên tục vẫn bị chặn bởi attempt_limit.
     * Gọi trong transaction ngắn; không giữ lock khi gọi FCM.
     */
    public List<UUID> claim(UUID tenantId, UUID leaseToken, LocalDateTime now, LocalDateTime leaseUntil, int limit) {
        @SuppressWarnings("unchecked")
        List<UUID> ids = em.createNativeQuery("""
                UPDATE notification.notification_recipient r
                   SET push_status = 'PROCESSING',
                       push_lease_token = :token,
                       push_lease_until = :leaseUntil,
                       push_last_attempt_at = :now,
                       push_attempt_count = r.push_attempt_count + 1
                 WHERE r.notification_recipient_id IN (
                        SELECT q.notification_recipient_id
                          FROM notification.notification_recipient q
                         WHERE q.tenant_id = :tenantId
                           AND ((q.push_status = 'PENDING' AND q.push_next_attempt_at <= :now)
                             OR (q.push_status = 'PROCESSING' AND q.push_lease_until < :now))
                         ORDER BY q.push_next_attempt_at
                         LIMIT :limit
                           FOR UPDATE SKIP LOCKED)
                RETURNING r.notification_recipient_id""", UUID.class)
                .setParameter("token", leaseToken).setParameter("leaseUntil", leaseUntil).setParameter("now", now)
                .setParameter("tenantId", tenantId).setParameter("limit", limit)
                .getResultList();
        return ids;
    }

    public List<Claimed> load(Collection<UUID> recipientIds) {
        if (recipientIds.isEmpty()) return List.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select r.notificationRecipientId, r.notification.notificationId, r.recipientUser.userId,
                       r.pushAttemptCount, r.pushAttemptLimit, r.notification.title, r.notification.body,
                       r.notification.payload, r.notification.notificationKey
                from NotificationRecipient r where r.notificationRecipientId in :ids""")
                .setParameter("ids", recipientIds).getResultList();
        List<Claimed> out = new ArrayList<>();
        for (Object[] r : rows) {
            out.add(new Claimed((UUID) r[0], (UUID) r[1], (UUID) r[2], (Integer) r[3], (Integer) r[4],
                    (String) r[5], (String) r[6], (String) r[7], (String) r[8]));
        }
        return out;
    }

    /** Số context (recipient row) của mỗi (notification,user) và context duy nhất nếu chỉ có một. */
    public Map<String, UUID> singleContextByNotificationUser(Collection<UUID> notificationIds, Collection<UUID> userIds) {
        if (notificationIds.isEmpty() || userIds.isEmpty()) return Map.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select r.notification.notificationId, r.recipientUser.userId, count(r), min(cp.personId)
                from NotificationRecipient r left join r.contextPerson cp
                where r.notification.notificationId in :n and r.recipientUser.userId in :u
                group by r.notification.notificationId, r.recipientUser.userId""")
                .setParameter("n", notificationIds).setParameter("u", userIds).getResultList();
        Map<String, UUID> map = new HashMap<>();
        for (Object[] r : rows) {
            if ((Long) r[2] == 1L && r[3] != null) map.put(r[0] + ":" + r[1], (UUID) r[3]);
        }
        return map;
    }

    /** Ghi kết quả cuối (ACCEPTED/FAILED/SKIPPED) cho các dòng còn giữ đúng lease token. */
    public int finish(Collection<UUID> ids, UUID leaseToken, String status, String errorCode, LocalDateTime now) {
        if (ids.isEmpty()) return 0;
        boolean accepted = "ACCEPTED".equals(status);
        String acceptedSet = accepted ? """
                , r.pushAcceptedAt = :now, r.deliveredAt = :now,
                  r.notificationRecipientStatus = com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus.SENT""" : "";
        var query = em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = :status, r.pushLastErrorCode = :code, r.pushLeaseToken = null,
                       r.pushLeaseUntil = null, r.pushNextAttemptAt = null""" + acceptedSet + """

                 where r.notificationRecipientId in :ids and r.pushLeaseToken = :token
                   and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PROCESSING""")
                .setParameter("status", com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.valueOf(status))
                .setParameter("code", errorCode)
                .setParameter("ids", ids).setParameter("token", leaseToken);
        if (accepted) query.setParameter("now", now);
        return query.executeUpdate();
    }

    /** Đặt lại PENDING với thời điểm retry tiếp theo (backoff). */
    public int reschedule(Collection<UUID> ids, UUID leaseToken, LocalDateTime nextAttempt, String errorCode) {
        if (ids.isEmpty()) return 0;
        return em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PENDING,
                       r.pushLastErrorCode = :code, r.pushLeaseToken = null, r.pushLeaseUntil = null,
                       r.pushNextAttemptAt = :next
                 where r.notificationRecipientId in :ids and r.pushLeaseToken = :token
                   and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PROCESSING""")
                .setParameter("code", errorCode).setParameter("next", nextAttempt)
                .setParameter("ids", ids).setParameter("token", leaseToken).executeUpdate();
    }

    /**
     * Retry thủ công: chỉ dòng FAILED với mã lỗi có thể phục hồi, và còn trong trần ngân sách thử lại
     * (limit + step <= cap). Mỗi lần retry cấp thêm {@code step} lần thử.
     */
    public int requeueFailed(UUID notificationId, Collection<String> retryableCodes, int step, int cap, LocalDateTime now) {
        return em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PENDING,
                       r.pushAttemptLimit = r.pushAttemptLimit + :step, r.pushNextAttemptAt = :now,
                       r.pushLeaseToken = null, r.pushLeaseUntil = null
                 where r.notification.notificationId = :id
                   and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.FAILED
                   and r.pushLastErrorCode in :codes and r.pushAttemptLimit + :step <= :cap""")
                .setParameter("step", step).setParameter("cap", cap).setParameter("now", now)
                .setParameter("id", notificationId).setParameter("codes", retryableCodes).executeUpdate();
    }

    public Map<String, Long> statusCounts(UUID notificationId) {
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select cast(r.pushStatus as string), count(r) from NotificationRecipient r
                where r.notification.notificationId = :id and r.pushStatus is not null group by r.pushStatus""")
                .setParameter("id", notificationId).getResultList();
        Map<String, Long> map = new HashMap<>();
        rows.forEach(r -> map.put((String) r[0], (Long) r[1]));
        return map;
    }
}
