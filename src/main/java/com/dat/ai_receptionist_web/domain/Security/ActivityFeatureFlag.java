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

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "activity_feature_flag", schema = "security")
public class ActivityFeatureFlag {
    @Id
    @Column(name = "feature_id", nullable = false, length = 100)
    private String featureId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
}
