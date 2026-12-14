package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_assessment_evidence", schema = "game")
public class GameAssessmentEvidence extends TenantScopedEntity {
    @Id @Column(name = "evidence_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "protocol_id", nullable = false) private String protocolId;
    @Column(name = "protocol_version", nullable = false) private int protocolVersion = 1;
    @Column(name = "axis", nullable = false) private String axis;
    @Column(name = "source_type", nullable = false) private String sourceType;
    @Column(name = "raw_value", nullable = false) private double rawValue;
    @Column(name = "normalized_score", nullable = false) private int normalizedScore;
    @Column(name = "status", nullable = false) private String status = "CONFIRMED";
    @Column(name = "session_ref") private String sessionRef;
    @Column(name = "recorded_by_user_id") private UUID recordedByUserId;
    @Column(name = "measured_at", nullable = false, updatable = false) private Instant measuredAt = Instant.now();
}
