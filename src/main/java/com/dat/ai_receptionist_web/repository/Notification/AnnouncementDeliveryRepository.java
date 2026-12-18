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
                          String title, String body, String payload, String key, UUID contextPersonId, boolean announcement,
                          boolean revoked, boolean remindPending, boolean accountUnread) {
        public Claimed(UUID recipientId, UUID notificationId, UUID userId, int attemptCount, int attemptLimit,
                       String title, String body, String payload, String key, UUID contextPersonId, boolean announcement,
                       boolean revoked) {
            this(recipientId, notificationId, userId, attemptCount, attemptLimit, title, body, payload, key,
                    contextPersonId, announcement, revoked, false, true);
        }

        public Claimed(UUID recipientId, UUID notificationId, UUID userId, int attemptCount, int attemptLimit,
                       String title, String body, String payload, String key, UUID contextPersonId, boolean announcement) {
            this(recipientId, notificationId, userId, attemptCount, attemptLimit, title, body, payload, key,
                    contextPersonId, announcement, false, false, true);
        }
    }

    private static final String NOT_REVOKED = """
            AND NOT EXISTS (SELECT 1 FROM notification.notification rv
                             WHERE rv.notification_id = q.notification_id AND rv.tenant_id = q.tenant_id
                               AND rv.revoked_at IS NOT NULL)
            """;

    /**
     * Thu hồi: chuyển các dòng chưa gửi (PENDING, hoặc PROCESSING đã quá lease) thành SKIPPED/ANNOUNCEMENT_REVOKED.
     * Dòng đang được worker giữ lease hợp lệ được để worker tự kết thúc (worker kiểm tra revoked lại ở bước load);
     * push đã tới FCM thì không thể thu hồi.
     */
    /** Tập con của {@code ids} đã bị thu hồi (đọc trực tiếp DB: worker gọi ngay trước khi gửi FCM). */
    public Set<UUID> revokedNotificationIds(Collection<UUID> ids) {
        if (ids.isEmpty()) return Set.of();
        return new HashSet<>(em.createQuery("""
                select n.notificationId from Notification n
                where n.notificationId in :ids and n.revokedAt is not null""", UUID.class)
                .setParameter("ids", ids).getResultList());
    }

    public int skipUnsentForRevoked(UUID notificationId, LocalDateTime now) {
        return em.createQuery("""
                update NotificationRecipient r
                   set r.remindPending = false, r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.SKIPPED,
                       r.pushLastErrorCode = 'ANNOUNCEMENT_REVOKED', r.pushLeaseToken = null, r.pushLeaseUntil = null,
                       r.pushNextAttemptAt = null
                 where r.notification.notificationId = :id
                   and (r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PENDING
                        or (r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PROCESSING
                            and r.pushLeaseUntil <= :now))""")
                .setParameter("id", notificationId).setParameter("now", now).executeUpdate();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public boolean hasDueRows(UUID tenantId, LocalDateTime now, boolean announcementsEnabled) {
        return Boolean.TRUE.equals(em.createNativeQuery("""
                SELECT EXISTS (
                    SELECT 1 FROM notification.notification_recipient q
                    WHERE q.tenant_id = :tenantId
                      AND (:announcementsEnabled OR EXISTS (SELECT 1 FROM notification.notification n
                             WHERE n.notification_id = q.notification_id AND n.tenant_id = q.tenant_id
                               AND n.publish_status IS NULL))
                      AND q.push_status IN ('PENDING', 'PROCESSING')
                      AND ((q.push_status = 'PENDING' AND q.push_next_attempt_at <= :now)
                        OR (q.push_status = 'PROCESSING' AND q.push_lease_until <= :now))
                      """ + NOT_REVOKED + """
                )
                """, Boolean.class).setParameter("tenantId", tenantId).setParameter("now", now)
                .setParameter("announcementsEnabled", announcementsEnabled).getSingleResult());
    }

    /**
     * Claim atomically (FOR UPDATE SKIP LOCKED): PENDING đến hạn, hoặc PROCESSING đã quá lease (worker chết).
     * attempt_count tăng lúc claim nên một dòng làm chết worker liên tục vẫn bị chặn bởi attempt_limit.
     * Gọi trong transaction ngắn; không giữ lock khi gọi FCM.
     */
    public List<UUID> claim(UUID tenantId, UUID leaseToken, LocalDateTime now, LocalDateTime leaseUntil,
                            int limit, boolean announcementsEnabled) {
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
                           AND EXISTS (SELECT 1 FROM core.tenant t
                                        WHERE t.tenant_id = :tenantId AND t.status = 'ACTIVE')
                           AND (:announcementsEnabled OR EXISTS (SELECT 1 FROM notification.notification n
                                  WHERE n.notification_id = q.notification_id AND n.tenant_id = q.tenant_id
                                    AND n.publish_status IS NULL))
                           AND q.push_status IN ('PENDING', 'PROCESSING')
                           AND ((q.push_status = 'PENDING' AND q.push_next_attempt_at <= :now)
                             OR (q.push_status = 'PROCESSING' AND q.push_lease_until <= :now))
                           """ + NOT_REVOKED + """
                         ORDER BY q.push_next_attempt_at, q.notification_recipient_id
                         LIMIT :limit
                           FOR UPDATE SKIP LOCKED)
                RETURNING r.notification_recipient_id""", UUID.class)
                .setParameter("token", leaseToken).setParameter("leaseUntil", leaseUntil).setParameter("now", now)
                .setParameter("tenantId", tenantId).setParameter("limit", limit)
                .setParameter("announcementsEnabled", announcementsEnabled)
                .getResultList();
        return ids;
    }

    public List<Claimed> load(Collection<UUID> recipientIds) {
        if (recipientIds.isEmpty()) return List.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select r.notificationRecipientId, r.notification.notificationId, r.recipientUser.userId,
                       r.pushAttemptCount, r.pushAttemptLimit, r.notification.title, r.notification.body,
                       r.notification.payload, r.notification.notificationKey, cp.personId,
                       case when r.notification.publishStatus is null then false else true end,
                       case when r.notification.revokedAt is null then false else true end,
                       r.remindPending,
                       case when exists (select 1 from NotificationRecipient x where x.notification = r.notification
                                         and x.recipientUser = r.recipientUser and x.read = false) then true else false end
                from NotificationRecipient r left join r.contextPerson cp
                where r.notificationRecipientId in :ids""")
                .setParameter("ids", recipientIds).getResultList();
        List<Claimed> out = new ArrayList<>();
        for (Object[] r : rows) {
            out.add(new Claimed((UUID) r[0], (UUID) r[1], (UUID) r[2], (Integer) r[3], (Integer) r[4],
                    (String) r[5], (String) r[6], (String) r[7], (String) r[8], (UUID) r[9], (Boolean) r[10], (Boolean) r[11], (Boolean) r[12], (Boolean) r[13]));
        }
        return out;
    }

    /** Số context (recipient row) của mỗi (notification,user) và context duy nhất nếu chỉ có một. */
    public Map<String, UUID> singleContextByNotificationUser(Collection<UUID> notificationIds, Collection<UUID> userIds) {
        if (notificationIds.isEmpty() || userIds.isEmpty()) return Map.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select r.notification.notificationId, r.recipientUser.userId, count(r), min(cast(cp.personId as string))
                from NotificationRecipient r left join r.contextPerson cp
                where r.notification.notificationId in :n and r.recipientUser.userId in :u
                group by r.notification.notificationId, r.recipientUser.userId""")
                .setParameter("n", notificationIds).setParameter("u", userIds).getResultList();
        Map<String, UUID> map = new HashMap<>();
        for (Object[] r : rows) {
            if ((Long) r[2] == 1L && r[3] != null) map.put(r[0] + ":" + r[1], UUID.fromString((String) r[3]));
        }
        return map;
    }

    /** Ghi kết quả cuối (ACCEPTED/FAILED/SKIPPED) cho các dòng còn giữ đúng lease token. */
    public int finish(Collection<UUID> ids, UUID leaseToken, String status, String errorCode, LocalDateTime now) {
        if (ids.isEmpty()) return 0;
        boolean accepted = "ACCEPTED".equals(status);
        String acceptedSet = accepted ? """
                , r.pushAcceptedAt = :now, r.deliveredAt = :now,
                  r.notificationRecipientStatus = com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus.SENT""" : """
                , r.notificationRecipientStatus = case when r.notificationRecipientStatus =
                  com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus.PENDING
                  and r.notification.notificationId in (select n.notificationId from Notification n where n.publishStatus is null)
                  then com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus.FAILED
                  else r.notificationRecipientStatus end""";
        var query = em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = :status, r.pushLastErrorCode = :code, r.remindPending = false, r.pushLeaseToken = null,
                       r.pushLeaseUntil = null, r.pushNextAttemptAt = null""" + acceptedSet + """

                 where r.notificationRecipientId in :ids and r.pushLeaseToken = :token
                   and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PROCESSING""")
                .setParameter("status", com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.valueOf(status))
                .setParameter("code", errorCode)
                .setParameter("ids", ids).setParameter("token", leaseToken);
        if (accepted) query.setParameter("now", now);
        return query.executeUpdate();
    }

    public void releaseUnsent(Collection<UUID> ids, UUID leaseToken) {
        em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PENDING,
                       r.pushLeaseToken = null, r.pushLeaseUntil = null,
                       r.pushAttemptCount = r.pushAttemptCount - 1
                 where r.notificationRecipientId in :ids and r.pushLeaseToken = :token
                   and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PROCESSING
                """).setParameter("ids", ids).setParameter("token", leaseToken).executeUpdate();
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

    /**
     * Nhắc người chưa đọc: xếp lại hàng đợi push cho dòng DẪN ĐẦU (không COALESCED, không đang xử lý) của mỗi TÀI KHOẢN
     * còn ít nhất một dòng chưa đọc trong announcement. Một câu lệnh có điều kiện ⇒ kiểm tra "chưa đọc" và xếp hàng
     * nguyên tử; không tạo dòng inbox mới. Cấp ngân sách thử mới {@code budget} lần.
     * @return số tài khoản được xếp lại hàng đợi
     */
    public int requeueUnreadLeads(UUID notificationId, int budget, int cap, Collection<String> retryableCodes, LocalDateTime now) {
        return em.createQuery("""
                update NotificationRecipient r
                   set r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.PENDING,
                       r.pushNextAttemptAt = :now,
                       r.pushAttemptLimit = case when r.pushAttemptCount + :budget > :cap then :cap
                                                 else r.pushAttemptCount + :budget end,
                       r.pushLeaseToken = null, r.pushLeaseUntil = null, r.remindPending = true
                 where r.notification.notificationId = :id
                   and r.pushStatus in (com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.ACCEPTED,
                                        com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.FAILED,
                                        com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.SKIPPED)
                   and r.pushAttemptCount < :cap
                   and (r.pushStatus <> com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.FAILED
                        or r.pushLastErrorCode in :codes)
                   and exists (select 1 from NotificationRecipient x where x.notification = r.notification
                               and x.recipientUser = r.recipientUser and x.read = false)""")
                .setParameter("id", notificationId).setParameter("budget", budget).setParameter("cap", cap)
                .setParameter("codes", retryableCodes).setParameter("now", now)
                .executeUpdate();
    }

    public List<com.dat.ai_receptionist_web.domain.Notification.Notification> lockAnnouncements(
            Collection<UUID> notificationIds) {
        if (notificationIds.isEmpty()) return List.of();
        return em.createQuery("""
                select n from Notification n
                where n.notificationId in :ids and n.publishStatus is not null
                order by n.notificationId
                """, com.dat.ai_receptionist_web.domain.Notification.Notification.class)
                .setParameter("ids", notificationIds)
                .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
    }

    public Map<UUID, Map<String, Long>> statusCounts(Collection<UUID> notificationIds) {
        if (notificationIds.isEmpty()) return Map.of();
        List<Object[]> rows = em.createQuery("""
                select r.notification.notificationId, cast(r.pushStatus as string), count(r)
                from NotificationRecipient r
                where r.notification.notificationId in :ids and r.pushStatus is not null
                group by r.notification.notificationId, r.pushStatus
                """, Object[].class).setParameter("ids", notificationIds).getResultList();
        Map<UUID, Map<String, Long>> totals = new HashMap<>();
        rows.forEach(r -> totals.computeIfAbsent((UUID) r[0], id -> new HashMap<>()).put((String) r[1], (Long) r[2]));
        return totals;
    }
}
