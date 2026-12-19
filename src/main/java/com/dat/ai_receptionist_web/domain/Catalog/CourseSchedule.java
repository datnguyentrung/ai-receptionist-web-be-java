package com.dat.ai_receptionist_web.domain.Catalog;


import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

/** Khoảng thời gian hoạt động của khóa học và khung giờ học cố định theo chi nhánh. */
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(name = "course_schedule", schema = "catalog", indexes = {
        @Index(name = "idx_course_schedule_course_period", columnList = "course_id,start_date,end_date,status"),
        @Index(name = "idx_course_schedule_branch_weekday_time", columnList = "branch_id,weekday,start_time")
})
public class CourseSchedule extends TenantScopedEntity {
    /** Mã định danh duy nhất của lịch khóa học. */
    @Id @GeneratedValue @UuidGenerator
    @Column(name = "course_schedule_id", nullable = false, updatable = false)
    private UUID courseScheduleId;

    /** Khóa học được áp dụng lịch này. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    /** Chi nhánh áp dụng khung giờ học. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    /** Thứ trong tuần diễn ra lớp học. */
    @Enumerated(EnumType.STRING)
    @Column(name = "weekday", nullable = false, length = 20)
    private Weekday weekday;

    /** Giờ bắt đầu lớp học. */
    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    /** Giờ kết thúc lớp học. */
    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    /** Ngày bắt đầu hiệu lực của lịch khóa học. */
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** Ngày kết thúc hiệu lực của lịch khóa học. */
    @Column(name = "end_date")
    private LocalDate endDate;

    /** Trạng thái hiện tại của lịch khóa học. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ScheduleStatus status;

    /** Loại buổi học được sinh từ lịch này. */
    @Enumerated(EnumType.STRING)
    @Column(name = "session_type", nullable = false, length = 20)
    @Builder.Default
    private SessionType sessionType = SessionType.STANDARD;

    /** Successor created by a dated type change; this version is immutable. */
    @Column(name = "successor_schedule_id")
    private UUID successorScheduleId;

    /** Thời điểm bản ghi được tạo. */
    @CreatedDate @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    /** Thời điểm bản ghi được cập nhật gần nhất. */
    @LastModifiedDate @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void validateTimes() {
        if (startTime != null && endTime != null && !endTime.isAfter(startTime)) {
            throw new IllegalStateException("End time must be after start time");
        }
    }
}
