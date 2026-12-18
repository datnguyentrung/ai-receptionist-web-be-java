package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.*;

/** Truy vấn đọc (history/detail/recipients/statistics) bằng aggregate subquery; không load recipient entity. */
@Repository
public class AnnouncementReadRepository {
    public static final List<String> KEYS = List.of("MANUAL_ANNOUNCEMENT", "URGENT_ANNOUNCEMENT");

    @PersistenceContext
    private EntityManager em;

    public record HistoryRow(UUID id, String title, String key, UUID senderUserId, UUID senderPersonId, String audienceSpec,
                             AnnouncementPublishStatus status, LocalDateTime publishedAt, long recipients, long accounts,
                             long read, long accepted, long failed, LocalDateTime revokedAt) {
    }

    public record HistoryFilter(String keyword, String targetType, String targetId, UUID senderUserId,
                                AnnouncementPublishStatus status, Boolean urgent, LocalDateTime from, LocalDateTime to,
                                UUID restrictToSender) {
    }

    public record Page<T>(List<T> content, long total) {
    }

    public Page<HistoryRow> history(HistoryFilter f, int page, int size, boolean ascending) {
        StringBuilder where = new StringBuilder(" where n.notificationKey in :keys");
        Map<String, Object> params = new HashMap<>();
        params.put("keys", KEYS);
        appendFilters(f, where, params);
        if (f.targetType() != null && !f.targetType().isBlank()) {
            List<UUID> matching = announcementIdsContainingTarget(f);
            if (matching.isEmpty()) {
                return new Page<>(List.of(), 0);
            }
            where.append(" and n.notificationId in :targetIds");
            params.put("targetIds", matching);
        }
        String select = """
                select n.notificationId, n.title, n.notificationKey, n.createdByUserId, n.createdByPersonId, n.audienceSpec,
                       n.publishStatus, coalesce(n.publishedAt, n.createdAt),
                       (select count(r) from NotificationRecipient r where r.notification = n),
                       (select count(distinct r.recipientUser.userId) from NotificationRecipient r where r.notification = n),
                       (select count(r) from NotificationRecipient r where r.notification = n and r.read = true),
                       (select count(r) from NotificationRecipient r where r.notification = n
                          and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.ACCEPTED),
                       (select count(r) from NotificationRecipient r where r.notification = n
                          and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.FAILED),
                       n.revokedAt
                from Notification n""" + where + " order by coalesce(n.publishedAt, n.createdAt) " + (ascending ? "asc" : "desc")
                + ", n.notificationId desc";
        Query q = em.createQuery(select);
        Query c = em.createQuery("select count(n) from Notification n" + where);
        params.forEach((k, v) -> {
            q.setParameter(k, v);
            c.setParameter(k, v);
        });
        q.setFirstResult(page * size).setMaxResults(size);
        @SuppressWarnings("unchecked") List<Object[]> rows = q.getResultList();
        List<HistoryRow> out = new ArrayList<>();
        for (Object[] r : rows) {
            out.add(new HistoryRow((UUID) r[0], (String) r[1], (String) r[2], (UUID) r[3], (UUID) r[4], (String) r[5],
                    (AnnouncementPublishStatus) r[6], (LocalDateTime) r[7], (Long) r[8], (Long) r[9], (Long) r[10],
                    (Long) r[11], (Long) r[12], (LocalDateTime) r[13]));
        }
        return new Page<>(out, (Long) c.getSingleResult());
    }

    private void appendFilters(HistoryFilter f, StringBuilder where, Map<String, Object> params) {
        if (f.restrictToSender() != null) {
            where.append(" and n.createdByUserId = :me");
            params.put("me", f.restrictToSender());
        } else if (f.senderUserId() != null) {
            where.append(" and n.createdByUserId = :sender");
            params.put("sender", f.senderUserId());
        }
        if (f.keyword() != null && !f.keyword().isBlank()) {
            where.append(" and lower(n.title) like :kw escape '!'");
            params.put("kw", AnnouncementLike.contains(f.keyword()));
        }
        if (f.status() != null) {
            where.append(" and n.publishStatus = :status");
            params.put("status", f.status());
        }
        if (f.urgent() != null) {
            where.append(f.urgent() ? " and n.notificationKey = 'URGENT_ANNOUNCEMENT'" : " and n.notificationKey = 'MANUAL_ANNOUNCEMENT'");
        }
        if (f.from() != null) {
            where.append(" and coalesce(n.publishedAt, n.createdAt) >= :from");
            params.put("from", f.from());
        }
        if (f.to() != null) {
            where.append(" and coalesce(n.publishedAt, n.createdAt) < :to");
            params.put("to", f.to());
        }
        // Lọc theo target xử lý riêng (jsonb containment, xem announcementIdsContainingTarget).
    }

    /** Số announcement tối đa lấy từ bước lọc target (mới nhất trước). */
    static final int TARGET_FILTER_CAP = 2000;

    /**
     * Lọc theo target bằng jsonb containment trên MỘT phần tử target ({"targets":[{"type":T,"id":ID}]}), nên type và id
     * luôn thuộc cùng một target (không còn khớp chéo như LIKE trên text). Dùng GIN jsonb_path_ops (V83).
     * Native vì JPQL không có toán tử {@code @>}; trả tối đa {@link #TARGET_FILTER_CAP} id mới nhất.
     * {@code targetType}/{@code targetId} đã được service validate (enum + chuẩn hóa) trước khi vào đây.
     */
    List<UUID> announcementIdsContainingTarget(HistoryFilter f) {
        String spec = targetSpecJson(f.targetType(), f.targetId());
        String sender = f.restrictToSender() != null ? " and n.created_by_user_id = :me" : "";
        Query q = em.createNativeQuery("""
                select n.notification_id from notification.notification n
                where n.tenant_id = :tenantId and n.notification_key in ('MANUAL_ANNOUNCEMENT', 'URGENT_ANNOUNCEMENT')
                  and n.audience_spec @> cast(:spec as jsonb)""" + sender + """

                order by coalesce(n.published_at, n.created_at) desc, n.notification_id desc""" + " limit " + TARGET_FILTER_CAP, UUID.class);
        q.setParameter("tenantId", com.dat.ai_receptionist_web.context.TenantContext.requireTenantId());
        q.setParameter("spec", spec);
        if (f.restrictToSender() != null) q.setParameter("me", f.restrictToSender());
        @SuppressWarnings("unchecked") List<UUID> ids = q.getResultList();
        return ids;
    }

    public static String targetSpecJson(String type, String id) {
        String element = "{\"type\":" + jsonString(type.trim())
                + (id == null || id.isBlank() ? "" : ",\"id\":" + jsonString(id.trim())) + "}";
        return "{\"targets\":[" + element + "]}";
    }

    private static String jsonString(String raw) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : raw.toCharArray()) {
            if (c < 0x20) continue;
            if (c == '"' || c == '\\') sb.append('\\');
            sb.append(c);
        }
        return sb.append('"').toString();
    }

    /** Tên người (OWNER person) theo person id, 1 query. */
    public Map<UUID, String> personNames(Collection<UUID> personIds) {
        if (personIds.isEmpty()) return Map.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery(
                "select p.personId, p.fullName from Person p where p.personId in :ids")
                .setParameter("ids", personIds).getResultList();
        Map<UUID, String> map = new HashMap<>();
        rows.forEach(r -> map.put((UUID) r[0], (String) r[1]));
        return map;
    }

    /** Tên hiển thị (owner person) theo user id, 1 query; fallback không trả số điện thoại (PII). */
    public Map<UUID, String> userNames(Collection<UUID> userIds) {
        if (userIds.isEmpty()) return Map.of();
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select up.user.userId, min(up.person.fullName) from UserPerson up
                where up.user.userId in :ids and up.active = true
                  and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER
                group by up.user.userId""").setParameter("ids", userIds).getResultList();
        Map<UUID, String> map = new HashMap<>();
        rows.forEach(r -> map.put((UUID) r[0], (String) r[1]));
        return map;
    }

    /** [recipientCount, uniqueAccounts, readCount] */
    public long[] recipientTotals(UUID notificationId) {
        Object[] r = (Object[]) em.createQuery("""
                select count(r), count(distinct r.recipientUser.userId), coalesce(sum(case when r.read = true then 1 else 0 end), 0)
                from NotificationRecipient r where r.notification.notificationId = :id""")
                .setParameter("id", notificationId).getSingleResult();
        return new long[]{(Long) r[0], (Long) r[1], ((Number) r[2]).longValue()};
    }

    /**
     * Số dòng FAILED mà retry thủ công sẽ thực sự requeue (cùng điều kiện với
     * {@code AnnouncementDeliveryRepository.requeueFailed}): mã lỗi phục hồi được và limit + step <= cap.
     */
    public long retryableFailedCount(UUID notificationId, Collection<String> retryableCodes, int step, int cap) {
        return (Long) em.createQuery("""
                select count(r) from NotificationRecipient r
                where r.notification.notificationId = :id
                  and r.pushStatus = com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus.FAILED
                  and r.pushLastErrorCode in :codes and r.pushAttemptLimit + :step <= :cap""")
                .setParameter("id", notificationId).setParameter("codes", retryableCodes)
                .setParameter("step", step).setParameter("cap", cap).getSingleResult();
    }

    public Map<String, Long> pushStatusCounts(UUID notificationId) {
        @SuppressWarnings("unchecked") List<Object[]> rows = em.createQuery("""
                select r.pushStatus, count(r) from NotificationRecipient r
                where r.notification.notificationId = :id and r.pushStatus is not null group by r.pushStatus""")
                .setParameter("id", notificationId).getResultList();
        Map<String, Long> map = new HashMap<>();
        rows.forEach(r -> map.put(r[0].toString(), (Long) r[1]));
        return map;
    }

    public record RecipientRow(UUID recipientId, UUID userId, UUID contextPersonId, String contextPersonName,
                               String audienceTypes, boolean read, LocalDateTime readAt, String pushStatus, String errorCode) {
    }

    public Page<RecipientRow> recipients(UUID notificationId, String keyword, Boolean read, String pushStatus,
                                         String audienceType, int page, int size) {
        StringBuilder from = new StringBuilder("""
                from NotificationRecipient r left join r.contextPerson cp
                where r.notification.notificationId = :id""");
        Map<String, Object> params = new HashMap<>();
        params.put("id", notificationId);
        if (read != null) {
            from.append(" and r.read = :read");
            params.put("read", read);
        }
        if (pushStatus != null && !pushStatus.isBlank()) {
            from.append(" and cast(r.pushStatus as string) = :ps");
            params.put("ps", pushStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (audienceType != null && !audienceType.isBlank()) {
            from.append(" and r.audienceTypes like :aud");
            params.put("aud", "%" + audienceType.trim().toUpperCase(Locale.ROOT) + "%");
        }
        if (keyword != null && !keyword.isBlank()) {
            from.append("""
                     and (lower(cp.fullName) like :kw escape '!' or exists (select 1 from UserPerson up
                          where up.user = r.recipientUser and lower(up.person.fullName) like :kw escape '!'))""");
            params.put("kw", AnnouncementLike.contains(keyword));
        }
        Query q = em.createQuery("""
                select r.notificationRecipientId, r.recipientUser.userId, cp.personId, cp.fullName, r.audienceTypes,
                       r.read, r.readAt, cast(r.pushStatus as string), r.pushLastErrorCode""" + " " + from
                + " order by r.createdAt, r.notificationRecipientId");
        Query c = em.createQuery("select count(r) " + from);
        params.forEach((k, v) -> {
            q.setParameter(k, v);
            c.setParameter(k, v);
        });
        q.setFirstResult(page * size).setMaxResults(size);
        @SuppressWarnings("unchecked") List<Object[]> rows = q.getResultList();
        List<RecipientRow> out = new ArrayList<>();
        for (Object[] r : rows) {
            out.add(new RecipientRow((UUID) r[0], (UUID) r[1], (UUID) r[2], (String) r[3], (String) r[4],
                    (Boolean) r[5], (LocalDateTime) r[6], (String) r[7], (String) r[8]));
        }
        return new Page<>(out, (Long) c.getSingleResult());
    }
}
