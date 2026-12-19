package com.dat.ai_receptionist_web.domain.Core;

import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Tư cách thành viên của một User toàn cục tại một Tenant cụ thể.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "tenant_membership", schema = "core",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_tenant_membership_tenant_user", columnNames = {"tenant_id", "user_id"})
        },
        indexes = {
                @Index(name = "idx_tenant_membership_user_status", columnList = "user_id,status")
        })
public class TenantMembership {
    /**
     * Mã định danh duy nhất của tư cách thành viên tenant.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "tenant_membership_id", nullable = false, updatable = false)
    private UUID tenantMembershipId;

    /**
     * Mã định danh của tenant mà người dùng trực thuộc.
     */
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    /**
     * Thông tin thực thể tenant tương ứng.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false, insertable = false, updatable = false)
    private Tenant tenant;

    /**
     * Tài khoản người dùng toàn cục sở hữu tư cách thành viên này.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * Trạng thái hoạt động của tư cách thành viên tại tenant.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private TenantMembershipStatus status = TenantMembershipStatus.ACTIVE;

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
     * Số phiên bản phục vụ kiểm soát đồng thời (optimistic locking).
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
