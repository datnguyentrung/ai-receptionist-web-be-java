package com.dat.ai_receptionist_web.domain.Training;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestPurpose;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter @Setter @Entity @EntityListeners(AuditingEntityListener.class)
@Table(name = "leave_request", schema = "training")
public class LeaveRequest extends TenantScopedEntity {
    @Id @GeneratedValue @UuidGenerator @Column(name = "leave_request_id", nullable = false, updatable = false)
    private UUID leaveRequestId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "person_id", nullable = false)
    private Person person;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "class_session_id", nullable = false)
    private ClassSession classSession;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private LeaveRequestPurpose purpose;
    @Column(nullable = false, length = 1000) private String reason;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private LeaveRequestStatus status = LeaveRequestStatus.PENDING;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "created_by_user_id", nullable = false)
    private User createdByUser;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reviewed_by_user_id") private User reviewedByUser;
    private LocalDateTime reviewedAt;
    @Column(length = 1000) private String reviewNote;
    @CreatedDate @Column(nullable = false, updatable = false) private LocalDateTime createdAt;
    @LastModifiedDate @Column(nullable = false) private LocalDateTime updatedAt;
}
