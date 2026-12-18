package com.dat.ai_receptionist_web.repository.Notification;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;
public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    void deleteByReferenceTypeAndReferenceIdIn(String referenceType, java.util.Collection<String> referenceIds);

    boolean existsByTenantIdAndOccurrenceKey(UUID tenantId, String occurrenceKey);

    java.util.Optional<Notification> findByTenantIdAndCreatedByUserIdAndClientRequestId(
            UUID tenantId, UUID createdByUserId, UUID clientRequestId);

    long countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(
            UUID tenantId, UUID createdByUserId, java.time.LocalDateTime after);

    /**
     * Khóa advisory mức transaction (tự nhả khi commit/rollback) để tuần tự hóa các lần gửi của CÙNG một người gửi trong
     * cùng tenant. Gọi ngay trước khi đếm rate limit trong transaction ghi ⇒ kiểm tra giới hạn là atomic.
     * Trả về 1 (giá trị không dùng); dạng subquery buộc PostgreSQL thực thi hàm.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as t", nativeQuery = true)
    long lockSenderRateWindow(@Param("key") String key);

    /** Danh sách legacy: loại mọi dòng announcement (key/publishStatus/audienceSpec). */
    @Query(value = """
            select n from Notification n
            where n.publishStatus is null and n.audienceSpec is null
              and (n.notificationKey is null or n.notificationKey not in ('MANUAL_ANNOUNCEMENT', 'URGENT_ANNOUNCEMENT'))
            """, countQuery = """
            select count(n) from Notification n
            where n.publishStatus is null and n.audienceSpec is null
              and (n.notificationKey is null or n.notificationKey not in ('MANUAL_ANNOUNCEMENT', 'URGENT_ANNOUNCEMENT'))
            """)
    org.springframework.data.domain.Page<Notification> findLegacyVisible(org.springframework.data.domain.Pageable pageable);
}
