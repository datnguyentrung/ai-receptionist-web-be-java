package com.dat.ai_receptionist_web.domain.Core;

import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Trung tâm / đơn vị thuê bao độc lập trong hệ thống multi-tenant.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "tenant", schema = "core", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tenant_code", columnNames = "code"),
        @UniqueConstraint(name = "uk_tenant_path", columnNames = "path")
})
public class Tenant {
    /**
     * Mã định danh duy nhất của tenant.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /**
     * Mã code duy nhất của tenant.
     */
    @Column(name = "code", nullable = false, length = 50)
    private String code;

    /**
     * Đường dẫn (slug/path) định danh của tenant trên URL.
     */
    @Column(name = "path", nullable = false, length = 100)
    private String path;

    /**
     * Tên hiển thị của trung tâm / tenant.
     */
    @Column(name = "name", nullable = false, length = 150)
    private String name;

    /**
     * Trạng thái hoạt động hiện tại của tenant.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private TenantStatus status = TenantStatus.ACTIVE;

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
