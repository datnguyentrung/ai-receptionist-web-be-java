package com.dat.ai_receptionist_web.dto.Game;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for the climbing-tower run API (/api/v1/game). */
public final class GameRunDtos {
    private GameRunDtos() {}

    // ---- Catalog ----
    public record CatalogResponse(
            String catalogVersion,
            String catalogHash,
            List<ChapterSpec> chapters,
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
            int victoryCoins,
            int victoryExp
    ) {}

    public record SkinSpec(
            String id,
            String name,
            String desc,
            int costG,
            String badge,
            String filter
    ) {}

    // ---- Responses ----
    public record RunResponse(
            UUID runId,
            String chapterId,
            String catalogVersion,
            String status,
            String scene,
            long seed,
            double lastSafeX,
            double lastSafeY,
            double bestHeight,
            List<String> visitedPlatformIds,
            int revision,
            Instant startedAt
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
            List<String> ownedSkinIds,
            String activeSkinId,
            Map<String, Boolean> tutorialFlags,
            RunResponse activeRun,
            int revision
    ) {}

    public record CheckpointResponse(
            RunResponse run,
            int coinsDelta,
            int totalCoins
    ) {}

    public record CompleteRunResponse(
            boolean completed,
            int rewardCoins,
            int rewardExp,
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

    /** Summit completion. The server only accepts it when the run visited the whole route to the gate platform. */
    public record CompleteRunRequest(Integer expectedRevision) {}

    public record EquipSkinRequest(String skinId) {}

    public record TutorialFlagsRequest(Map<String, Boolean> flags) {}
}
