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
import java.util.*;
import com.fasterxml.jackson.annotation.JsonIgnore;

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
        @Index(name = "idx_mkt_account_tenant_active", columnList = "tenant_id,active,platform")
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
     * Tập mã định danh các nhóm marketing được phép sử dụng tài khoản này.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    // Join by the globally unique PK only. Mixing the generated PK with an inherited
    // tenant property creates a synthetic Hibernate property that can overwrite the ID.
    // The database supplies tenant_id and enforces both composite tenant foreign keys.
    @CollectionTable(name = "marketing_social_account_team", schema = "marketing",
        joinColumns = @JoinColumn(name = "marketing_social_account_id", referencedColumnName = "marketing_social_account_id"))
    @Column(name = "marketing_team_id", nullable = false)
    @Builder.Default
    private Set<UUID> marketingTeamIds = new HashSet<>();

    /**
     * Access token đã mã hóa dùng để gọi API của nền tảng.
     */
    @JsonIgnore
    @Column(name = "access_token_encrypted", columnDefinition = "text")
    private String accessTokenEncrypted;

    /**
     * Cho phép dùng tài khoản để đồng bộ tự động.
     */
    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;

    /**
     * Thời điểm hết hạn của access token.
     */
    @Column(name = "token_expires_at")
    private LocalDateTime tokenExpiresAt;

    /**
     * Số lần đồng bộ thất bại liên tiếp của tài khoản.
     */
    @Column(name = "consecutive_sync_failures", nullable = false)
    @Builder.Default
    private int consecutiveSyncFailures = 0;

    /**
     * Mã lỗi đồng bộ gần nhất của tài khoản.
     */
    @Column(name = "last_sync_error_code", length = 80)
    private String lastSyncErrorCode;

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
