package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingContentType;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingContentStatus;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingSyncStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.annotations.Check;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Một bài đăng cụ thể trên một nền tảng; chứa chỉ số gần nhất và lịch đồng bộ.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_content", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_content_external", columnNames = {"tenant_id", "platform", "external_post_id"}),
        @UniqueConstraint(name = "uk_mkt_content_url_hash", columnNames = {"tenant_id", "platform", "url_hash"})
}, indexes = {
        @Index(name = "idx_mkt_content_tenant_published", columnList = "tenant_id,published_at"),
        @Index(name = "idx_mkt_content_team_published", columnList = "tenant_id,marketing_team_id,published_at"),
        @Index(name = "idx_mkt_content_person_published", columnList = "tenant_id,primary_person_id,published_at"),
        @Index(name = "idx_mkt_content_platform_published", columnList = "tenant_id,platform,published_at"),
        @Index(name = "idx_mkt_content_account", columnList = "tenant_id,marketing_social_account_id"),
        @Index(name = "idx_mkt_content_next_sync", columnList = "tenant_id,next_sync_at")
})
@Check(constraints = "((view_count IS NULL OR view_count >= 0) AND (like_count IS NULL OR like_count >= 0) AND (comment_count IS NULL OR comment_count >= 0) AND (share_count IS NULL OR share_count >= 0) AND (reach_count IS NULL OR reach_count >= 0))" +
        " AND (sync_failure_count >= 0)")
public class MarketingContent extends TenantScopedEntity {
    /**
     * Thời điểm yêu cầu đồng bộ thủ công gần nhất để duy trì thời gian chờ giữa các lần đồng bộ.
     */
    @Column(name = "last_manual_sync_requested_at")
    private LocalDateTime lastManualSyncRequestedAt;
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_content_id", nullable = false, updatable = false)
    private UUID marketingContentId;

    /**
     * Nhóm chịu trách nhiệm bài đăng; null nếu không phân nhóm.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "marketing_team_id")
    private MarketingTeam marketingTeam;

    /**
     * Tài khoản mạng xã hội sở hữu bài đăng nếu đã kết nối.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "marketing_social_account_id")
    private MarketingSocialAccount marketingSocialAccount;

    /**
     * Người chịu trách nhiệm chính; chỉ một người cho mỗi bài đăng.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "primary_person_id", nullable = false)
    private Person primaryPerson;

    /**
     * Tài khoản người dùng chịu trách nhiệm chính của bài đăng.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "primary_user_id", nullable = false)
    private User primaryUser;

    /**
     * Nền tảng của bài đăng.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, length = 30)
    private MarketingPlatform platform;

    /**
     * Loại nội dung đã xuất bản.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "content_type", nullable = false, length = 30)
    private MarketingContentType contentType;

    /**
     * ID bài đăng trên nền tảng; null khi chưa xác định được.
     */
    @Column(name = "external_post_id", length = 255)
    private String externalPostId;

    /**
     * URL chính thức đã được Service chuẩn hóa, loại bỏ tham số theo dõi không cần thiết.
     */
    @Column(name = "canonical_url", nullable = false, length = 2048)
    private String canonicalUrl;

    /**
     * SHA-256 của URL chuẩn hóa để chống trùng mà không lập index trên URL dài.
     */
    @Column(name = "url_hash", nullable = false, length = 64)
    private String urlHash;

    /**
     * Tiêu đề hoặc mô tả ngắn của nội dung.
     */
    @Column(name = "title", nullable = false, length = 255)
    private String title;

    /**
     * URL ảnh xem trước nếu nền tảng cung cấp; có thể hết hạn.
     */
    @Column(name = "thumbnail_url", length = 2048)
    private String thumbnailUrl;

    /**
     * Ghi chú nội bộ khi khai báo bài đăng.
     */
    @Column(name = "note", length = 1000)
    private String note;

    /**
     * Thời điểm bài đăng được xuất bản trên nền tảng.
     */
    @Column(name = "published_at", nullable = false)
    private LocalDateTime publishedAt;

    /**
     * Trạng thái tồn tại của bài đăng trên nền tảng.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private MarketingContentStatus status = MarketingContentStatus.PUBLISHED;

    /**
     * Lượt xem; null nếu nền tảng không cung cấp hoặc chưa thu thập được.
     */
    @Column(name = "view_count")
    private Long viewCount;

    /**
     * Lượt thích hoặc reaction theo quy ước nền tảng; null nếu nền tảng không cung cấp hoặc chưa thu thập được.
     */
    @Column(name = "like_count")
    private Long likeCount;

    /**
     * Lượt bình luận; null nếu nền tảng không cung cấp hoặc chưa thu thập được.
     */
    @Column(name = "comment_count")
    private Long commentCount;

    /**
     * Lượt chia sẻ; null nếu nền tảng không cung cấp hoặc chưa thu thập được.
     */
    @Column(name = "share_count")
    private Long shareCount;

    /**
     * Số người tiếp cận theo định nghĩa nền tảng; null nếu nền tảng không cung cấp hoặc chưa thu thập được.
     */
    @Column(name = "reach_count")
    private Long reachCount;

    /**
     * Kết quả đồng bộ gần nhất.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "sync_status", nullable = false, length = 30)
    @Builder.Default
    private MarketingSyncStatus syncStatus = MarketingSyncStatus.PENDING;

    /**
     * Thời điểm lấy chỉ số thành công gần nhất.
     */
    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    /**
     * Thời điểm đến hạn đồng bộ; null nếu không đồng bộ tự động.
     */
    @Column(name = "next_sync_at")
    private LocalDateTime nextSyncAt;

    /**
     * Số lần đồng bộ thất bại liên tiếp để tính retry/backoff.
     */
    @Column(name = "sync_failure_count", nullable = false)
    @Builder.Default
    private int syncFailureCount = 0;

    /**
     * Mã lỗi an toàn gần nhất; không lưu token hoặc response nhạy cảm.
     */
    @Column(name = "last_sync_error", length = 100)
    private String lastSyncError;

    /**
     * Thời điểm bản ghi được tạo.
     */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Thời điểm bản ghi được cập nhật gần nhất.
     */
    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Phiên bản dùng để kiểm soát cập nhật đồng thời.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Tạo lại hash từ URL chuẩn hóa trước khi lưu; Service chịu trách nhiệm chuẩn hóa URL. */
    @PrePersist
    @PreUpdate
    private void calculateUrlHash() {
        if (canonicalUrl == null || canonicalUrl.isBlank()) {
            throw new IllegalStateException("Marketing content URL is required");
        }
        try {
            urlHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalUrl.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
