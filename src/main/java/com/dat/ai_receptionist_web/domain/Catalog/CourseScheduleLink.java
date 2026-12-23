package com.dat.ai_receptionist_web.domain.Catalog;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Liên kết một lịch học gốc của khóa khác để dùng chung cho khóa hiện tại với vai trò riêng. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "course_schedule_link", schema = "catalog",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_course_schedule_link_course_schedule",
                columnNames = {"course_id", "course_schedule_id"}
        ),
        indexes = {
                @Index(name = "idx_course_schedule_link_course_status", columnList = "course_id,status"),
                @Index(name = "idx_course_schedule_link_schedule", columnList = "course_schedule_id")
        })
public class CourseScheduleLink extends TenantScopedEntity {
    /** Mã định danh duy nhất của liên kết lịch khóa học. */
    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "course_schedule_link_id", nullable = false, updatable = false)
    private UUID courseScheduleLinkId;

    /** Khóa học đích được gắn thêm lịch học dùng chung. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    /** Lịch khóa học gốc (thuộc khóa học khác) được chia sẻ. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_schedule_id", nullable = false)
    private CourseSchedule courseSchedule;

    /** Vai trò của lịch học này đối với khóa học đích (REQUIRED hoặc STANDARD). */
    @Enumerated(EnumType.STRING)
    @Column(name = "session_type", nullable = false, length = 20)
    private SessionType sessionType;

    /** Trạng thái hiệu lực của liên kết lịch học. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ScheduleStatus status = ScheduleStatus.ACTIVE;

    /** Ngày bắt đầu áp dụng liên kết (null nếu theo ngày bắt đầu của lịch gốc). */
    @Column(name = "start_date")
    private LocalDate startDate;

    /** Ngày kết thúc áp dụng liên kết (null nếu theo ngày kết thúc của lịch gốc). */
    @Column(name = "end_date")
    private LocalDate endDate;

    /** Thời điểm bản ghi được tạo. */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Thời điểm bản ghi được cập nhật gần nhất. */
    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void validateDates() {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalStateException("Link end date must not precede start date");
        }
    }

    /** Kiểm tra liên kết có phủ trọn khoảng thời gian [from, to] hay không. */
    public boolean coversPeriod(LocalDate from, LocalDate to) {
        return status == ScheduleStatus.ACTIVE
                && (startDate == null || !startDate.isAfter(from))
                && (endDate == null || !endDate.isBefore(to));
    }
}
