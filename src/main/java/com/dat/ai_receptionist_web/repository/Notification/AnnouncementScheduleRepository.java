package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.AnnouncementSchedule;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Lưu trữ lịch hẹn. Mọi chuyển trạng thái là UPDATE có điều kiện (compare-and-set) nên race giữa cancel / sửa / worker
 * và giữa nhiều instance luôn có đúng một người thắng; không dựa vào khóa ở tầng ứng dụng.
 */
@Repository
public class AnnouncementScheduleRepository {
    @PersistenceContext
    private EntityManager em;

    public AnnouncementSchedule save(AnnouncementSchedule s) {
        em.persist(s);
        em.flush();
        return s;
    }

    public void detach(AnnouncementSchedule s) {
        em.detach(s);
    }

    public Optional<AnnouncementSchedule> find(UUID tenantId, UUID id) {
        return em.createQuery("select s from AnnouncementSchedule s where s.announcementScheduleId = :id and s.tenantId = :t",
                        AnnouncementSchedule.class).setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst();
    }

    public Optional<AnnouncementSchedule> findByRequest(UUID tenantId, UUID userId, UUID clientRequestId) {
        return em.createQuery("""
                        select s from AnnouncementSchedule s
                        where s.tenantId = :t and s.createdByUserId = :u and s.clientRequestId = :c""", AnnouncementSchedule.class)
                .setParameter("t", tenantId).setParameter("u", userId).setParameter("c", clientRequestId)
                .getResultStream().findFirst();
    }

    public record Page(List<AnnouncementSchedule> content, long total) {
    }

    /** {@code ownerOnly} != null ⇒ chỉ lịch của người đó. */
    public Page list(UUID tenantId, UUID ownerOnly, String status, int page, int size) {
        StringBuilder where = new StringBuilder(" where s.tenantId = :t");
        if (ownerOnly != null) where.append(" and s.createdByUserId = :u");
        if (status != null) where.append(" and s.status = :st");
        var q = em.createQuery("select s from AnnouncementSchedule s" + where + " order by s.scheduledAt desc, s.announcementScheduleId desc",
                AnnouncementSchedule.class);
        var c = em.createQuery("select count(s) from AnnouncementSchedule s" + where, Long.class);
        for (var query : List.of(q, c)) {
            query.setParameter("t", tenantId);
            if (ownerOnly != null) query.setParameter("u", ownerOnly);
            if (status != null) query.setParameter("st", status);
        }
        q.setFirstResult(page * size).setMaxResults(size);
        return new Page(q.getResultList(), c.getSingleResult());
    }

    /** SCHEDULED → CANCELED. false ⇒ đã chuyển sang trạng thái khác (worker đã nhận, hoặc đã hủy). */
    public boolean cancel(UUID tenantId, UUID id, UUID byUser, LocalDateTime now) {
        return em.createQuery("""
                        update AnnouncementSchedule s set s.status = 'CANCELED', s.canceledAt = :now, s.canceledByUserId = :by,
                               s.updatedAt = :now
                         where s.announcementScheduleId = :id and s.tenantId = :t and s.status = 'SCHEDULED'""")
                .setParameter("now", now).setParameter("by", byUser).setParameter("id", id).setParameter("t", tenantId)
                .executeUpdate() == 1;
    }

    /** Sửa nội dung/thời điểm chỉ khi vẫn SCHEDULED (compare-and-set trên status). */
    public boolean update(UUID tenantId, UUID id, LocalDateTime scheduledAt, String payload, String fingerprint,
                          int recipientCount, String recipientHash, LocalDateTime now) {
        return em.createNativeQuery("""
                        UPDATE notification.announcement_schedule
                           SET scheduled_at = :at, next_attempt_at = NULL, payload = cast(:payload as jsonb), request_fingerprint = :fp,
                               recipient_count_at_schedule = :rc, recipient_set_hash = :rh, updated_at = :now
                         WHERE announcement_schedule_id = :id AND tenant_id = :t AND status = 'SCHEDULED'""")
                .setParameter("at", scheduledAt).setParameter("payload", payload).setParameter("fp", fingerprint)
                .setParameter("rc", recipientCount).setParameter("rh", recipientHash)
                .setParameter("now", now).setParameter("id", id).setParameter("t", tenantId)
                .executeUpdate() == 1;
    }

    /**
     * Claim nguyên tử (FOR UPDATE SKIP LOCKED): SCHEDULED đến hạn, hoặc PROCESSING đã quá lease (worker chết).
     * attempt_count tăng lúc claim ⇒ một lịch làm chết worker liên tục bị chặn bởi trần số lần.
     */
    @SuppressWarnings("unchecked")
    public List<UUID> claimDue(UUID tenantId, UUID token, LocalDateTime now, LocalDateTime leaseUntil, int limit) {
        return em.createNativeQuery("""
                        UPDATE notification.announcement_schedule s
                           SET status = 'PROCESSING', lease_token = :token, lease_until = :leaseUntil,
                               attempt_count = s.attempt_count + 1, updated_at = :now
                         WHERE s.announcement_schedule_id IN (
                                SELECT q.announcement_schedule_id FROM notification.announcement_schedule q
                                 WHERE q.tenant_id = :t
                                   AND ((q.status = 'SCHEDULED' AND COALESCE(q.next_attempt_at, q.scheduled_at) <= :now)
                                     OR (q.status = 'PROCESSING' AND q.lease_until <= :now))
                                 ORDER BY q.scheduled_at, q.announcement_schedule_id
                                 LIMIT :limit
                                   FOR UPDATE SKIP LOCKED)
                        RETURNING s.announcement_schedule_id""", UUID.class)
                .setParameter("token", token).setParameter("leaseUntil", leaseUntil).setParameter("now", now)
                .setParameter("t", tenantId).setParameter("limit", limit).getResultList();
    }

    /** PROCESSING → SENT, chỉ khi còn giữ đúng lease token. */
    public boolean markSent(UUID id, UUID token, UUID notificationId, LocalDateTime now) {
        return em.createQuery("""
                        update AnnouncementSchedule s set s.status = 'SENT', s.notificationId = :n, s.executedAt = :now,
                               s.leaseToken = null, s.leaseUntil = null, s.updatedAt = :now
                         where s.announcementScheduleId = :id and s.leaseToken = :token and s.status = 'PROCESSING'""")
                .setParameter("n", notificationId).setParameter("now", now).setParameter("id", id)
                .setParameter("token", token).executeUpdate() == 1;
    }

    /** PROCESSING → FAILED (kèm lý do), chỉ khi còn giữ đúng lease token. */
    public boolean markFailed(UUID id, UUID token, String reason, LocalDateTime now) {
        return em.createQuery("""
                        update AnnouncementSchedule s set s.status = 'FAILED', s.failureReason = :r, s.executedAt = :now,
                               s.leaseToken = null, s.leaseUntil = null, s.updatedAt = :now
                         where s.announcementScheduleId = :id and s.leaseToken = :token and s.status = 'PROCESSING'""")
                .setParameter("r", reason).setParameter("now", now).setParameter("id", id)
                .setParameter("token", token).executeUpdate() == 1;
    }

    /** Số lịch đang chờ/đang chạy của một người tạo (giới hạn queue flooding). */
    public long countPending(UUID tenantId, UUID userId) {
        return em.createQuery("""
                        select count(s) from AnnouncementSchedule s
                        where s.tenantId = :t and s.createdByUserId = :u and s.status in ('SCHEDULED', 'PROCESSING')""", Long.class)
                .setParameter("t", tenantId).setParameter("u", userId).getSingleResult();
    }

    /** Khóa advisory theo transaction để kiểm tra giới hạn + insert của cùng một người là atomic. */
    public void lockOwner(String key) {
        em.createNativeQuery("select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as t")
                .setParameter("key", key).getSingleResult();
    }

    /** SCHEDULED quá hạn quá cutoff ⇒ FAILED/SCHEDULE_EXPIRED (kể cả khi cờ hẹn giờ đang tắt). Trả số dòng. */
    public int expireStale(UUID tenantId, LocalDateTime cutoff, LocalDateTime now) {
        return em.createQuery("""
                        update AnnouncementSchedule s set s.status = 'FAILED', s.failureReason = 'SCHEDULE_EXPIRED',
                               s.executedAt = :now, s.updatedAt = :now
                         where s.tenantId = :t and s.status = 'SCHEDULED' and s.scheduledAt < :cutoff""")
                .setParameter("t", tenantId).setParameter("cutoff", cutoff).setParameter("now", now).executeUpdate();
    }

    /**
     * Hoãn do rate limit: PROCESSING → SCHEDULED, trả lại lượt claim (attempt_count - 1). {@code scheduled_at} gốc
     * KHÔNG đổi; thời điểm thử lại nằm ở {@code next_attempt_at}, nên max-lateness (tính từ scheduled_at) vẫn chặn
     * số lần hoãn: quá hạn thì {@link #expireStale} chuyển FAILED/SCHEDULE_EXPIRED.
     */
    public boolean defer(UUID id, UUID token, LocalDateTime next, LocalDateTime now) {
        return em.createQuery("""
                        update AnnouncementSchedule s set s.status = 'SCHEDULED', s.nextAttemptAt = :next, s.leaseToken = null,
                               s.leaseUntil = null, s.attemptCount = s.attemptCount - 1, s.updatedAt = :now
                         where s.announcementScheduleId = :id and s.leaseToken = :token and s.status = 'PROCESSING'
                           and s.attemptCount > 0""")
                .setParameter("next", next).setParameter("now", now).setParameter("id", id)
                .setParameter("token", token).executeUpdate() == 1;
    }

    public boolean hasDue(UUID tenantId, LocalDateTime now) {
        return !em.createQuery("""
                        select s.announcementScheduleId from AnnouncementSchedule s
                        where s.tenantId = :t and ((s.status = 'SCHEDULED' and coalesce(s.nextAttemptAt, s.scheduledAt) <= :now)
                           or (s.status = 'PROCESSING' and s.leaseUntil <= :now))""", UUID.class)
                .setParameter("t", tenantId).setParameter("now", now).setMaxResults(1).getResultList().isEmpty();
    }
}
