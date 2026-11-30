package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetScope;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.annotations.Check;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Chỉ tiêu theo kỳ và phạm vi trung tâm, nhóm, mặc định cá nhân hoặc cá nhân cụ thể.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_target", schema = "marketing", indexes = {
        @Index(name = "idx_mkt_target_scope_period", columnList = "tenant_id,scope,target_type,period_type,period_start,period_end")
})
@Check(constraints = "(period_end > period_start)" +
        " AND (target_value > 0)" +
        " AND ((scope IN ('TENANT','USER_DEFAULT') AND marketing_team_id IS NULL AND user_id IS NULL) OR (scope = 'TEAM' AND marketing_team_id IS NOT NULL AND user_id IS NULL) OR (scope = 'USER' AND user_id IS NOT NULL AND marketing_team_id IS NULL))")
public class MarketingTarget extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_target_id", nullable = false, updatable = false)
    private UUID marketingTargetId;

    /**
     * Phạm vi áp dụng chỉ tiêu.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 30)
    private MarketingTargetScope scope;

    /**
     * Nhóm được giao chỉ tiêu; chỉ dùng khi scope là TEAM.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "marketing_team_id")
    private MarketingTeam marketingTeam;

    /**
     * Nhân sự được giao chỉ tiêu; chỉ dùng khi scope là USER.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    /**
     * Chỉ số được giao, không phải kết quả đã đạt.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 30)
    private MarketingTargetType targetType;

    /**
     * Loại kỳ để KPI tuần, tháng, quý có thể tồn tại đồng thời.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false, length = 30)
    private MarketingTargetPeriod periodType;

    /**
     * Ngày bắt đầu kỳ, bao gồm ngày này.
     */
    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    /**
     * Ngày kết thúc kỳ, không bao gồm ngày này.
     */
    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    /**
     * Số lượng cần đạt trong kỳ; lớn hơn 0.
     */
    @Column(name = "target_value", nullable = false)
    private int targetValue;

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
