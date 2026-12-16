package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.GameExperimentalProperties;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.ExperimentalFeatureFlags;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class GameExperimentalFeatureFlagsService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final GameExperimentalProperties props;

    public boolean isAcceptanceEnabled() {
        return props.isAcceptanceEnabled();
    }

    public boolean allowsTemplate(GameContentCatalog template) {
        if (template == null || !GameContentCatalog.TYPE_MISSION_TEMPLATE.equals(template.getContentType())
                || !"RELEASED".equals(template.getStatus()) || template.getContentVersion() < 1) {
            return false;
        }
        JsonNode spec;
        try {
            spec = template.getSpecJson() != null ? MAPPER.readTree(template.getSpecJson()) : MAPPER.createObjectNode();
        } catch (Exception e) {
            return false;
        }
        boolean experimentalEconomyFlag = spec.path("experimentalEconomyFlag").asBoolean(true);
        if (experimentalEconomyFlag && !isAcceptanceEnabled()) {
            return false;
        }
        String verificationKind = spec.path("verificationKind").asText("");
        if ("QUIZ".equals(verificationKind)) {
            return "TKD_KNOWLEDGE".equals(template.getGroupName())
                    || "CENTER_KNOWLEDGE".equals(template.getGroupName());
        }
        if ("COACH_CONFIRM".equals(verificationKind)) {
            return "ATTENDANCE".equals(template.getGroupName());
        }
        if (!props.isAiCameraEnabled() || !"AI_CAMERA".equals(verificationKind)) return false;
        String motionId = spec.path("motionId").asText("");
        String challengeMode = spec.path("challengeMode").asText("");
        String version = "HIGH_LEG_SWING".equals(motionId) ? "5.0.2" : "5.0.1";
        return isAllowedAlgorithmVersion(version) && switch (motionId + "/" + challengeMode) {
            case "HIGH_KNEE_RUN/REP", "HIGH_KNEE_RUN/SPEED_UP", "HIGH_KNEE_RAISE/REP",
                 "HIGH_LEG_SWING/PRECISION", "LEG_FLICK/RANDOM_REFLEX", "LEG_FLICK/SURVIVAL" -> true;
            default -> false;
        };
    }

    public ExperimentalFeatureFlags getFlags(UUID tenantId) {
        return new ExperimentalFeatureFlags(
                props.isAiCameraEnabled(),
                props.isPilotConservativeCapsEnabled(),
                Collections.unmodifiableMap(new LinkedHashMap<>(props.getExperimentalParams()))
        );
    }

    public boolean isFlagEnabled(String flagName) {
        return Boolean.TRUE.equals(props.getExperimentalParams().get(flagName));
    }

    public int getDailyStatPointsCap() {
        return Math.max(1, props.getDailyStatPointsCap());
    }

    public int getDailyDurationCapSec() {
        return Math.max(60, props.getDailyDurationCapSec());
    }

    public int getBaseStatPoints(String difficulty, Integer templateOverride) {
        if (templateOverride != null && templateOverride >= 0) {
            return templateOverride;
        }
        return props.getBaseStatPointsByDifficulty().getOrDefault(difficulty, 2);
    }

    public int getQualityBonusMax(String difficulty, Integer templateOverride) {
        if (!isFlagEnabled("EXP_MOTION_QUALITY_BONUS")) {
            return 0;
        }
        if (templateOverride != null && templateOverride >= 0) {
            return templateOverride;
        }
        return props.getQualityBonusMaxByDifficulty().getOrDefault(difficulty, 1);
    }

    public int getDefaultBaseCoins() {
        return Math.max(0, props.getDefaultBaseCoins());
    }

    public int getDefaultBaseExp() {
        return Math.max(0, props.getDefaultBaseExp());
    }

    public double clampAdvancedMultiplier(Double configured) {
        double raw = configured != null ? configured : props.getDefaultAdvancedMultiplier();
        return Math.max(props.getMinAdvancedMultiplier(), Math.min(props.getMaxAdvancedMultiplier(), raw));
    }

    public int getMilestoneCoins(int milestone) {
        return Math.max(0, props.getMilestoneCoins().getOrDefault(milestone, 0));
    }

    public int getMilestoneExp(int milestone) {
        return Math.max(0, props.getMilestoneExp().getOrDefault(milestone, 0));
    }

    public int getAttendanceCoins() {
        return Math.max(0, props.getAttendanceCoins());
    }

    public int getAttendanceExp() {
        return Math.max(0, props.getAttendanceExp());
    }

    public int getAttendanceJ() {
        return Math.max(0, props.getAttendanceJ());
    }

    public int getDailyQuizCoins() {
        return Math.max(0, props.getDailyQuizCoins());
    }

    public int getDailyQuizExp() {
        return Math.max(0, props.getDailyQuizExp());
    }

    public int getFormDecayGraceDays() {
        return Math.max(0, props.getFormDecayGraceDays());
    }

    public int getFormDecayFloor() {
        return Math.max(0, Math.min(100, props.getFormDecayFloor()));
    }

    public List<Integer> getFormDecayDailySteps() {
        return props.getFormDecayDailySteps();
    }

    public boolean isCoachRestOverrideEnabled() {
        return props.isCoachRestOverrideEnabled() && isFlagEnabled("EXP_COACH_REST_FREEZE");
    }

    public boolean isAllowedAlgorithmVersion(String version) {
        if (version == null || version.isBlank()) {
            return false;
        }
        return props.getAllowedAlgorithmVersions().contains(version);
    }

    public int getMaxValidCountMultiplier() {
        return Math.max(1, props.getMaxValidCountMultiplier());
    }

    public int getMaxMissCountBound() {
        return Math.max(1, props.getMaxMissCountBound());
    }

    public long getMaxClientElapsedMsBuffer() {
        return Math.max(0L, props.getMaxClientElapsedMsBuffer());
    }
}
