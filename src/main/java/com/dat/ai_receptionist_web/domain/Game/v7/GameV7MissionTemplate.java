package com.dat.ai_receptionist_web.domain.Game.v7;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_v7_mission_template", schema = "game")
public class GameV7MissionTemplate {
    @Id
    @Column(name = "template_pk_id")
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "template_id", nullable = false)
    private String templateId;

    @Column(name = "template_version", nullable = false)
    private int templateVersion = 1;

    @Column(name = "mission_group", nullable = false)
    private String missionGroup;

    @Column(name = "verification_kind", nullable = false)
    private String verificationKind;

    @Column(name = "motion_id")
    private String motionId;

    @Column(name = "challenge_mode")
    private String challengeMode;

    @Column(name = "quiz_category")
    private String quizCategory;

    @Column(name = "tier", nullable = false)
    private String tier;

    @Column(name = "title", nullable = false)
    private String title = "";

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description = "";

    @Column(name = "supported_difficulties_json", nullable = false, columnDefinition = "TEXT")
    private String supportedDifficultiesJson = "[\"EASY\",\"MEDIUM\",\"HARD\"]";

    @Column(name = "difficulty_profiles_json", nullable = false, columnDefinition = "TEXT")
    private String difficultyProfilesJson = "{}";

    @Column(name = "stat_weights_json", nullable = false, columnDefinition = "TEXT")
    private String statWeightsJson = "{}";

    @Column(name = "reward_policy_json", nullable = false, columnDefinition = "TEXT")
    private String rewardPolicyJson = "{}";

    @Column(name = "safety_eligibility_json", nullable = false, columnDefinition = "TEXT")
    private String safetyEligibilityJson = "{}";

    @Column(name = "experimental_economy_flag", nullable = false)
    private boolean experimentalEconomyFlag = true;

    @Column(name = "released", nullable = false)
    private boolean released = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
