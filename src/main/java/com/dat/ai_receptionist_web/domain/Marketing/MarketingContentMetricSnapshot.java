package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Ảnh chụp chỉ số tích lũy tại thời điểm đồng bộ thành công; chỉ ghi thêm, không cập nhật liên tục.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "marketing_content_metric_snapshot", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_snapshot_content_time", columnNames = {"tenant_id", "marketing_content_id", "captured_at"})
})
@Check(constraints = "((view_count IS NULL OR view_count >= 0) AND (like_count IS NULL OR like_count >= 0) AND (comment_count IS NULL OR comment_count >= 0) AND (share_count IS NULL OR share_count >= 0) AND (reach_count IS NULL OR reach_count >= 0))")
public class MarketingContentMetricSnapshot extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_content_metric_snapshot_id", nullable = false, updatable = false)
    private UUID marketingContentMetricSnapshotId;

    /**
     * Bài đăng được thu thập chỉ số.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "marketing_content_id", nullable = false, updatable = false)
    private MarketingContent marketingContent;

    /**
     * Thời điểm lấy dữ liệu thành công, do Service cung cấp.
     */
    @Column(name = "captured_at", nullable = false, updatable = false)
    private LocalDateTime capturedAt;

    /**
     * Lượt xem; null nếu chỉ số không được cung cấp.
     */
    @Column(name = "view_count", updatable = false)
    private Long viewCount;

    /**
     * Lượt thích hoặc reaction theo quy ước nền tảng; null nếu chỉ số không được cung cấp.
     */
    @Column(name = "like_count", updatable = false)
    private Long likeCount;

    /**
     * Lượt bình luận; null nếu chỉ số không được cung cấp.
     */
    @Column(name = "comment_count", updatable = false)
    private Long commentCount;

    /**
     * Lượt chia sẻ; null nếu chỉ số không được cung cấp.
     */
    @Column(name = "share_count", updatable = false)
    private Long shareCount;

    /**
     * Số người tiếp cận theo định nghĩa nền tảng; null nếu chỉ số không được cung cấp.
     */
    @Column(name = "reach_count", updatable = false)
    private Long reachCount;
}
