package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_commander_axis_score", schema = "game")
public class GameCommanderAxisScore extends TenantScopedEntity {
    @Id @Column(name = "axis_score_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "axis", nullable = false) private String axis;
    @Column(name = "confirmed_score_b") private Integer confirmedScoreB;
    @Column(name = "provisional_score_a") private Integer provisionalScoreA;
    @Column(name = "protocol_version", nullable = false) private int protocolVersion = 1;
    @Column(name = "last_measured_at") private Instant lastMeasuredAt;
    @Column(name = "review_required", nullable = false) private boolean reviewRequired = false;
    @Version private int version;
}
