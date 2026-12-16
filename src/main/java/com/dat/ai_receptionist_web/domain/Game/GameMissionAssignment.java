package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDate;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_mission_assignment", schema = "game")
public class GameMissionAssignment extends TenantScopedEntity {
    @Id @Column(name = "assignment_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "local_date", nullable = false) private LocalDate localDate;
    @Column(name = "mission_group", nullable = false) private String missionGroup;
    @Column(name = "template_id", nullable = false) private String templateId;
    @Column(name = "params_json", nullable = false, columnDefinition = "TEXT") private String paramsJson;
    @Column(name = "status", nullable = false) private String status = "AVAILABLE";
    @Column(name = "quiz_attempts_used", nullable = false) private int quizAttemptsUsed = 0;
    @Column(name = "move_attempts_used", nullable = false) private int moveAttemptsUsed = 0;
    @Column(name = "catalog_version", nullable = false) private String catalogVersion = "6.0.0";
    @Column(name = "business_date") private LocalDate businessDate;
    @Column(name = "swap_used", nullable = false) private boolean swapUsed = false;
    @Column(name = "standard_completed_count", nullable = false) private int standardCompletedCount = 0;
    @Column(name = "milestones_claimed_json", nullable = false, columnDefinition = "TEXT") private String milestonesClaimedJson = "[]";
    @Column(name = "daily_duration_used_sec", nullable = false) private int dailyDurationUsedSec = 0;
    @Version private int version;
}
