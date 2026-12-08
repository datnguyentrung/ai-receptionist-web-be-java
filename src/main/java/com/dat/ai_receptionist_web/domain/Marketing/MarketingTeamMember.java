package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamMemberRole;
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
 * Tư cách tham gia nhóm của một tài khoản; giữ lịch sử khi rời hoặc gia nhập lại.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_team_member", schema = "marketing", indexes = {
        @Index(name = "idx_mkt_member_user_history", columnList = "tenant_id,user_id,joined_at"),
        @Index(name = "idx_mkt_member_team_history", columnList = "tenant_id,marketing_team_id,joined_at")
})
@Check(constraints = "(left_at IS NULL OR left_at > joined_at)")
public class MarketingTeamMember extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_team_member_id", nullable = false, updatable = false)
    private UUID marketingTeamMemberId;

    /**
     * Nhóm Marketing của thành viên.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "marketing_team_id", nullable = false, updatable = false)
    private MarketingTeam marketingTeam;

    /**
     * Tài khoản thành viên đã thuộc trung tâm.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    /**
     * Hồ sơ cá nhân được chọn gắn với thành viên trong nhóm.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    private Person person;

    /**
     * Vai trò trong nhóm, không thay thế quyền Security.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    @Builder.Default
    private MarketingTeamMemberRole role = MarketingTeamMemberRole.MEMBER;

    /**
     * Thời điểm bắt đầu tham gia nhóm.
     */
    @Column(name = "joined_at", nullable = false, updatable = false)
    private LocalDateTime joinedAt;

    /**
     * Thời điểm rời nhóm; null nghĩa là còn tham gia.
     */
    @Column(name = "left_at")
    private LocalDateTime leftAt;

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
