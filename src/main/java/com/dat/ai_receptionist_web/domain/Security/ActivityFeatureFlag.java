package com.dat.ai_receptionist_web.domain.Security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Cờ bật hoặc tắt tính năng hoạt động trong hệ thống bảo mật.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "activity_feature_flag", schema = "security")
public class ActivityFeatureFlag {
    /**
     * Mã định danh duy nhất của tính năng.
     */
    @Id
    @Column(name = "feature_id", nullable = false, length = 100)
    private String featureId;

    /**
     * Trạng thái bật hoặc tắt của tính năng.
     */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /**
     * Thời điểm cập nhật trạng thái gần nhất.
     */
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
}
