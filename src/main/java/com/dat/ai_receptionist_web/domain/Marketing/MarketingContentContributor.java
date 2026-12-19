package com.dat.ai_receptionist_web.domain.Marketing;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Người tham gia thực hiện bài đăng, không bao gồm người chịu trách nhiệm chính.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "marketing_content_contributor", schema = "marketing", uniqueConstraints = {
        @UniqueConstraint(name = "uk_mkt_contributor_content_person", columnNames = {"tenant_id", "marketing_content_id", "person_id"})
}, indexes = {
        @Index(name = "idx_mkt_contributor_person", columnList = "tenant_id,person_id,marketing_content_id")
})
public class MarketingContentContributor extends TenantScopedEntity {
    /**
     * Mã định danh duy nhất của bản ghi.
     */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "marketing_content_contributor_id", nullable = false, updatable = false)
    private UUID marketingContentContributorId;

    /**
     * Bài đăng mà nhân sự tham gia thực hiện.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "marketing_content_id", nullable = false, updatable = false)
    private MarketingContent marketingContent;

    /**
     * Tài khoản nhân sự tham gia.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id", nullable = false, updatable = false)
    private Person person;

    /**
     * Tài khoản người dùng của nhân sự tham gia.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    /**
     * Thời điểm bản ghi được tạo.
     */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
