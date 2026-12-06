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

/**
 * Đơn xin nghỉ tập của một cá nhân đối với một buổi tập cụ thể.
 * Quản lý thông tin xin nghỉ, lý do, trạng thái và kết quả xét duyệt.
 */
@Getter
@Setter
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "leave_request", schema = "training")
public class LeaveRequest extends TenantScopedEntity {

    // ID định danh duy nhất của đơn xin nghỉ.
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "leave_request_id", nullable = false, updatable = false)
    private UUID leaveRequestId;

    // Cá nhân được xin nghỉ trong buổi tập.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id", nullable = false)
    private Person person;

    // Buổi tập cụ thể mà cá nhân đăng ký xin nghỉ.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_session_id", nullable = false)
    private ClassSession classSession;

    // Buổi tập bù được đề xuất kèm theo đơn xin nghỉ (không bắt buộc).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "makeup_class_session_id")
    private ClassSession makeupClassSession;

    // Gói học (lượt đăng ký) áp dụng cho buổi tập xin nghỉ.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_enrollment_id")
    private StudentEnrollment studentEnrollment;

    // Xác nhận chấp nhận mất buổi nếu không đăng ký tập bù.
    @Column(name = "accept_forfeit", nullable = false)
    private boolean acceptForfeit = false;

    // Mục đích xin nghỉ, dùng để phân loại theo nghiệp vụ.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LeaveRequestPurpose purpose;

    // Lý do xin nghỉ do người tạo đơn cung cấp.
    @Column(nullable = false, length = 1000)
    private String reason;

    // Trạng thái xử lý đơn xin nghỉ, mặc định là chờ xét duyệt.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LeaveRequestStatus status = LeaveRequestStatus.PENDING;

    // Tài khoản thực hiện tạo đơn, có thể tạo cho bản thân hoặc người khác.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_user_id", nullable = false)
    private User createdByUser;

    // Tài khoản thực hiện xét duyệt đơn xin nghỉ.
    // Có thể để trống khi đơn chưa được xét duyệt.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_user_id")
    private User reviewedByUser;

    // Thời điểm thực hiện xét duyệt đơn xin nghỉ.
    @Column
    private LocalDateTime reviewedAt;

    // Ghi chú của người xét duyệt, có thể chứa lý do chấp thuận hoặc từ chối.
    @Column(length = 1000)
    private String reviewNote;

    // Thời điểm tạo đơn, được tự động ghi nhận và không cho phép cập nhật.
    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // Thời điểm cập nhật gần nhất của đơn, được tự động ghi nhận.
    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedAt;
}