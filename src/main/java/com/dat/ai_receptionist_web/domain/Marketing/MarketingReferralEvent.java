package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingReferralEventType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.annotations.Check;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Sự kiện truy cập, bắt đầu chat hoặc ghi danh của TBot; phục vụ đo phễu theo mã giới thiệu.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_referral_event", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_ref_event_key", columnNames = {"tenant_id", "event_key"})
}, indexes = {
        @Index(name = "idx_mkt_ref_event_time", columnList = "tenant_id,event_type,occurred_at"),
        @Index(name = "idx_mkt_ref_user_event_time", columnList = "tenant_id,referrer_user_id,event_type,occurred_at"),
        @Index(name = "idx_mkt_ref_visitor_time", columnList = "tenant_id,visitor_id,occurred_at"),
        @Index(name = "idx_mkt_ref_visit", columnList = "tenant_id,visit_id"),
        @Index(name = "idx_mkt_ref_team_event_time", columnList = "tenant_id,marketing_team_id,event_type,occurred_at"),
        @Index(name = "idx_mkt_ref_lead", columnList = "tenant_id,lead_id")
})
@Check(constraints = "((event_type = 'LEAD_CREATED' AND lead_id IS NOT NULL) OR (event_type IN ('VISIT', 'CHAT_STARTED') AND lead_id IS NULL))")
public class MarketingReferralEvent extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_referral_event_id", nullable = false, updatable = false)
    private UUID marketingReferralEventId;

    /**
     * Người giới thiệu đã xác thực; null với lượt truy cập không có người giới thiệu.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "referrer_user_id", updatable = false)
    private User referrerUser;

    /**
     * Nhóm được quy công tại thời điểm truy cập nếu xác định được; không suy đoán khi mơ hồ.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "marketing_team_id", updatable = false)
    private MarketingTeam marketingTeam;

    /**
     * UUID ngẫu nhiên của trình duyệt/thiết bị, không phải định danh một con người.
     */
    @Column(name = "visitor_id", nullable = false, updatable = false)
    private UUID visitorId;

    /**
     * UUID phiên quy công dùng chung cho các sự kiện trong một hành trình TBot.
     */
    @Column(name = "visit_id", nullable = false, updatable = false)
    private UUID visitId;

    /**
     * Loại sự kiện; chỉ ghi một lần theo khóa chống trùng do Service cấp.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 30)
    private MarketingReferralEventType eventType;

    /**
     * Lead được tạo thành công; bắt buộc với LEAD_CREATED và null ở sự kiện khác.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lead_id", updatable = false)
    private Lead lead;

    /**
     * Khóa idempotency xác định bởi backend từ event type và visitId hoặc leadId.
     */
    @Column(name = "event_key", nullable = false, updatable = false, length = 80)
    private String eventKey;

    /**
     * Thời điểm server ghi nhận sự kiện.
     */
    @CreatedDate
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private LocalDateTime occurredAt;
}
