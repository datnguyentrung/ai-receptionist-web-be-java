package com.dat.ai_receptionist_web.dto.Game;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GameRunDtos {
    private GameRunDtos() {}

    // ---- Catalog DTOs ----
    public record CatalogResponse(
            String catalogVersion,
            String catalogHash,
            List<ChapterSpec> chapters,
            List<TechniqueSpec> techniques,
            List<EnhancementSpec> enhancements,
            List<UltimateSpec> ultimates,
            List<SkinSpec> skins
    ) {}

    public record PlatformSpec(
            String id,
            double x,
            double y,
            double width,
            double height,
            String kind,
            int coinReward
    ) {}

    public record SealSpec(
            String id,
            String platformId,
            double x,
            double y,
            boolean preferTechnique
    ) {}

    public record RockSpec(double x, double y, double r) {}

    public record BossSpec(
            String id,
            String name,
            String title,
            int maxHp,
            double radius,
            double spawnX,
            double spawnY,
            double moveSpeed,
            double telegraphSecPhase1,
            double telegraphSecPhase2,
            double attackCadencePhase1,
            double attackCadencePhase2,
            int circleDamage,
            double circleRadius,
            int projectileDamage,
            double projectileSpeed,
            int fanCountPhase1,
            int fanCountPhase2,
            double phase2HpRatio,
            double vulnerableSec,
            double recoverySec,
            List<Double> lootThresholds,
            List<RockSpec> rocks,
            String themeColor
    ) {}

    public record ChapterSpec(
            String id,
            int order,
            String name,
            String subtitle,
            int version,
            double worldWidth,
            double groundY,
            double summitY,
            double gateX,
            double gateY,
            List<PlatformSpec> platforms,
            List<SealSpec> seals,
            BossSpec boss,
            int victoryCoins,
            int victoryExp
    ) {}

    public record TechniqueSpec(
            String id,
            String name,
            String shortName,
            String kind,
            boolean isStarter,
            double activationMin,
            double activationMax,
            double impactMin,
            double impactMax,
            int damage,
            double rate,
            double windupRatio,
            double step,
            double cooldown,
            int kiGain,
            String color,
            String description
    ) {}

    public record EnhancementSpec(
            String id,
            String name,
            String description,
            String kind,
            int maxStacks
    ) {}

    public record UltimateSpec(
            String id,
            String name,
            String description,
            boolean ownedByDefault,
            String unlockCondition,
            int kiCost,
            double gapMin,
            double gapMax,
            boolean requiresLos,
            String damageFormula,
            double baseDamageMultiplier,
            String videoUrl,
            int durationMs
    ) {}

    public record SkinSpec(
            String id,
            String name,
            String desc,
            int costG,
            String badge,
            String filter
    ) {}

    // ---- Physical & Combat Stats ----
    public record PhysicalSnapshotDto(
            String studentId,
            int version,
            String source,
            String updatedAt,
            double strength,
            double endurance,
            double speed,
            double agility
    ) {}

    public record CombatStatsDto(
            double damageMult,
            int maxHp,
            double speedMult,
            double cadenceMult,
            double climbRecoverMult,
            int sourceVersion
    ) {}

    // ---- Run Build & Offers ----
    public record RunBuildDto(
            List<String> techniques,
            Map<String, Integer> enhancements,
            double powerMult,
            double rateMult,
            double moveMult,
            double kiGainMult,
            boolean pierce,
            boolean homing,
            int shotRange,
            int hp,
            int maxHp,
            List<String> appliedOfferIds
    ) {}

    public record UpgradeOptionDto(
            String id,
            String category,
            String name,
            String description,
            int currentStacks,
            int maxStacks
    ) {}

    public record OfferResponse(
            UUID offerId,
            String sourceType,
            String sourceId,
            List<UpgradeOptionDto> choices,
            String status,
            String selectedOptionId,
            int runRevision
    ) {}

    public record PregeneratedOfferDto(
            String sourceType,
            String sourceId,
            List<UpgradeOptionDto> choices
    ) {}

    // ---- Progress & Run Responses ----
    public record RunResponse(
            UUID runId,
            String chapterId,
            String catalogVersion,
            String status,
            String scene,
            long seed,
            boolean gateUnlocked,
            double lastSafeX,
            double lastSafeY,
            double bestHeight,
            List<String> visitedPlatformIds,
            List<String> collectedSealIds,
            List<Double> bossLootClaimedThresholds,
            PhysicalSnapshotDto physicalSnapshot,
            CombatStatsDto combatStats,
            RunBuildDto climbingBuild,
            RunBuildDto activeBuild,
            UUID activeBossAttemptId,
            int revision,
            Instant startedAt,
            List<PregeneratedOfferDto> pregeneratedOffers
    ) {}

    public record PurchaseTechniqueRequest(
            String idempotencyKey
    ) {}

    public record ProgressResponse(
            UUID playerId,
            UUID tenantId,
            String catalogVersion,
            int coins,
            int diamonds,
            int exp,
            int level,
            List<String> unlockedChapterIds,
            List<String> completedChapterIds,
            List<String> ownedTechniqueIds,
            List<String> ownedUltimateIds,
            String equippedUltimateId,
            List<String> ownedSkinIds,
            String activeSkinId,
            Map<String, Boolean> tutorialFlags,
            PhysicalSnapshotDto physicalSnapshot,
            CombatStatsDto combatStats,
            RunResponse activeRun,
            int revision,
            List<String> equippedLoadout,
            int unlockedLoadoutSlots
    ) {
        public ProgressResponse(
                UUID playerId,
                UUID tenantId,
                String catalogVersion,
                int coins,
                int exp,
                int level,
                List<String> unlockedChapterIds,
                List<String> completedChapterIds,
                List<String> ownedUltimateIds,
                String equippedUltimateId,
                List<String> ownedSkinIds,
                String activeSkinId,
                Map<String, Boolean> tutorialFlags,
                PhysicalSnapshotDto physicalSnapshot,
                CombatStatsDto combatStats,
                RunResponse activeRun,
                int revision,
                List<String> equippedLoadout,
                int unlockedLoadoutSlots
        ) {
            this(playerId, tenantId, catalogVersion, coins, 0, exp, level,
                    unlockedChapterIds, completedChapterIds, List.of("tolo", "bande"),
                    ownedUltimateIds, equippedUltimateId, ownedSkinIds, activeSkinId,
                    tutorialFlags, physicalSnapshot, combatStats, activeRun, revision,
                    equippedLoadout, unlockedLoadoutSlots);
        }

        public ProgressResponse(
                UUID playerId,
                UUID tenantId,
                String catalogVersion,
                int coins,
                int exp,
                int level,
                List<String> unlockedChapterIds,
                List<String> completedChapterIds,
                List<String> ownedUltimateIds,
                String equippedUltimateId,
                List<String> ownedSkinIds,
                String activeSkinId,
                Map<String, Boolean> tutorialFlags,
                PhysicalSnapshotDto physicalSnapshot,
                CombatStatsDto combatStats,
                RunResponse activeRun,
                int revision
        ) {
            this(playerId, tenantId, catalogVersion, coins, exp, level, unlockedChapterIds, completedChapterIds,
                    ownedUltimateIds, equippedUltimateId, ownedSkinIds, activeSkinId, tutorialFlags,
                    physicalSnapshot, combatStats, activeRun, revision, List.of("tolo"), 1);
        }
    }

    public record CheckpointResponse(
            RunResponse run,
            int coinsDelta,
            int totalCoins
    ) {}

    public record BossAttemptResponse(
            UUID attemptId,
            UUID runId,
            String chapterId,
            String equippedUltimateId,
            String status,
            int runRevision,
            Instant startedAt,
            List<String> equippedLoadout
    ) {
        public BossAttemptResponse(
                UUID attemptId,
                UUID runId,
                String chapterId,
                String equippedUltimateId,
                String status,
                int runRevision,
                Instant startedAt
        ) {
            this(attemptId, runId, chapterId, equippedUltimateId, status, runRevision, startedAt, List.of("tolo"));
        }
    }

    public record BossFinishResponse(
            boolean verified,
            String verificationReason,
            String outcome,
            int rewardCoins,
            int rewardExp,
            int newCoins,
            int newExp,
            int newLevel,
            boolean leveledUp,
            String unlockedChapterId,
            ProgressResponse progress
    ) {}

    public record AbandonResponse(boolean abandoned) {}

    // ---- Requests ----
    public record StartRunRequest(String chapterId, String catalogVersion) {}

    public record RunEventInput(Integer seq, String eventType, Map<String, Object> payload) {}

    public record CheckpointRequest(
            Integer expectedRevision,
            List<String> platformIds,
            Double lastSafeX,
            Double lastSafeY,
            Double bestHeight,
            List<RunEventInput> events
    ) {}

    public record RequestOfferRequest(
            Integer expectedRevision,
            String sourceType,
            String sourceId
    ) {}

    public record SelectOfferRequest(
            Integer expectedRevision,
            String optionId
    ) {}

    public record BossGateRequest(Integer expectedRevision) {}

    public record StartBossAttemptRequest(
            Integer expectedRevision,
            String equippedUltimateId,
            List<String> loadout
    ) {
        public StartBossAttemptRequest(Integer expectedRevision, String equippedUltimateId) {
            this(expectedRevision, equippedUltimateId, null);
        }
    }

    public record EquipLoadoutRequest(List<String> techniqueIds) {}

    public record UltimateCastInput(
            String castId,
            String ultimateId,
            Double damage,
            Double clockSec
    ) {}

    public record OfferSelectionInput(
            String sourceType,
            String sourceId,
            String optionId
    ) {}

    public record FinishBossAttemptRequest(
            Integer expectedRevision,
            String outcome,
            Double clockSec,
            Double damageDone,
            List<UltimateCastInput> ultimateCasts,
            List<Double> bossLootClaimedThresholds,
            List<RunEventInput> events,
            List<OfferSelectionInput> offerSelections,
            List<String> collectedSealIds,
            Map<String, Boolean> tutorialFlags,
            List<String> platformIds
    ) {
        public FinishBossAttemptRequest(
                Integer expectedRevision,
                String outcome,
                Double clockSec,
                Double damageDone,
                List<UltimateCastInput> ultimateCasts,
                List<Double> bossLootClaimedThresholds,
                List<RunEventInput> events
        ) {
            this(expectedRevision, outcome, clockSec, damageDone, ultimateCasts, bossLootClaimedThresholds, events, null, null, null, null);
        }

        public FinishBossAttemptRequest(
                Integer expectedRevision,
                String outcome,
                Double clockSec,
                Double damageDone,
                List<UltimateCastInput> ultimateCasts,
                List<Double> bossLootClaimedThresholds,
                List<RunEventInput> events,
                List<OfferSelectionInput> offerSelections,
                List<String> collectedSealIds,
                Map<String, Boolean> tutorialFlags
        ) {
            this(expectedRevision, outcome, clockSec, damageDone, ultimateCasts, bossLootClaimedThresholds, events, offerSelections, collectedSealIds, tutorialFlags, null);
        }
    }

    public record EquipUltimateRequest(String ultimateId) {}

    public record EquipSkinRequest(String skinId) {}

    public record TutorialFlagsRequest(Map<String, Boolean> flags) {}
}
