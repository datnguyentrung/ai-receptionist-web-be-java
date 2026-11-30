package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Page, kênh hoặc tài khoản mạng xã hội được trung tâm kết nối để theo dõi chỉ số.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_social_account", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_account_external", columnNames = {"tenant_id", "platform", "external_account_id"})
}, indexes = {
        @Index(name = "idx_mkt_account_tenant_active", columnList = "tenant_id,active,platform"),
        @Index(name = "idx_mkt_account_tenant_team", columnList = "tenant_id,marketing_team_id")
})
public class MarketingSocialAccount extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_social_account_id", nullable = false, updatable = false)
    private UUID marketingSocialAccountId;

    /**
     * Nền tảng cung cấp tài khoản.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, length = 30)
    private MarketingPlatform platform;

    /**
     * ID Page, channel hoặc tài khoản do nền tảng cấp.
     */
    @Column(name = "external_account_id", nullable = false, length = 255)
    private String externalAccountId;

    /**
     * Tên hiển thị của tài khoản mạng xã hội.
     */
    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    /**
     * Nhóm quản lý tài khoản; null nếu là tài khoản chung trung tâm.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "marketing_team_id")
    private MarketingTeam marketingTeam;

    /**
     * Tham chiếu đến secret được quản lý an toàn; không chứa access token.
     */
    @Column(name = "credential_ref", length = 255)
    private String credentialRef;

    /**
     * Cho phép dùng tài khoản để đồng bộ tự động.
     */
    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;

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
}
