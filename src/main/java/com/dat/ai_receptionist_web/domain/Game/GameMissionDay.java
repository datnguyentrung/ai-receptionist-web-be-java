package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_mission_day", schema = "game")
public class GameMissionDay extends TenantScopedEntity {
    public static final String GROUP_DAILY = "DAILY";
    public static final String GROUP_REST_OVERRIDE = "REST_OVERRIDE";

    @Id
    @Column(name = "mission_day_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;

    @Column(name = "mission_group", nullable = false, length = 24)
    private String missionGroup = GROUP_DAILY;

    @Column(name = "template_id", length = 32)
    private String templateId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "params_json", nullable = false, columnDefinition = "jsonb")
    private String paramsJson = "{}";

    @Column(name = "status", nullable = false, length = 24)
    private String status = "AVAILABLE";

    @Column(name = "quiz_attempts_used", nullable = false)
    private int quizAttemptsUsed = 0;

    @Column(name = "move_attempts_used", nullable = false)
    private int moveAttemptsUsed = 0;

    @Column(name = "catalog_version", nullable = false, length = 32)
    private String catalogVersion = "v7.5.2";

    @Column(name = "swap_used", nullable = false)
    private boolean swapUsed = false;

    @Column(name = "standard_completed_count", nullable = false)
    private int standardCompletedCount = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "milestones_claimed", nullable = false, columnDefinition = "jsonb")
    private String milestonesClaimedJson = "[]";

    @Column(name = "daily_duration_used_sec", nullable = false)
    private int dailyDurationUsedSec = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "slots", nullable = false, columnDefinition = "jsonb")
    private String slotsJson = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rest_override", columnDefinition = "jsonb")
    private String restOverrideJson;

    @Version
    @Column(name = "version", nullable = false)
    private int version = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
