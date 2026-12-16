package com.dat.ai_receptionist_web.domain.Game.v7;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_v7_daily_slot", schema = "game")
public class GameV7DailySlot extends TenantScopedEntity {
    @Id
    @Column(name = "daily_slot_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "daily_assignment_id", nullable = false)
    private UUID dailyAssignmentId;

    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;

    @Column(name = "slot_id", nullable = false)
    private String slotId;

    @Column(name = "slot_type", nullable = false)
    private String slotType;

    @Column(name = "template_id", nullable = false)
    private String templateId;

    @Column(name = "template_version", nullable = false)
    private int templateVersion = 1;

    @Column(name = "mission_group", nullable = false)
    private String missionGroup;

    @Column(name = "playable_difficulty", nullable = false)
    private String playableDifficulty = "EASY";

    @Column(name = "unlocked_difficulty_max", nullable = false)
    private String unlockedDifficultyMax = "EASY";

    @Column(name = "state", nullable = false)
    private String state = "ASSIGNED";

    @Column(name = "first_completed_at")
    private Instant firstCompletedAt;

    @Column(name = "eligible", nullable = false)
    private boolean eligible = true;

    @Column(name = "ineligible_reason")
    private String ineligibleReason;

    @Column(name = "fallback_template_id")
    private String fallbackTemplateId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
