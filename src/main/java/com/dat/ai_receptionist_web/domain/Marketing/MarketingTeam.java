package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Nhóm Marketing của một trung tâm, độc lập với cơ sở đào tạo.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_team", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_team_tenant_name", columnNames = {"tenant_id", "name"})
}, indexes = {
        @Index(name = "idx_mkt_team_tenant_status", columnList = "tenant_id,status")
})
public class MarketingTeam extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_team_id", nullable = false, updatable = false)
    private UUID marketingTeamId;

    /**
     * Tên nhóm, duy nhất trong phạm vi trung tâm.
     */
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /**
     * Mô tả nhiệm vụ của nhóm.
     */
    @Column(name = "description", length = 500)
    private String description;

    /**
     * Trạng thái hoạt động của nhóm.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private MarketingTeamStatus status = MarketingTeamStatus.ACTIVE;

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
