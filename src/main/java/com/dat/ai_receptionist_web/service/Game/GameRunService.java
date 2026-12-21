package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.dat.ai_receptionist_web.service.Game.GameProfileEconomyService.BatchRewardResult;
import com.dat.ai_receptionist_web.service.Game.GameProfileEconomyService.RewardClaimItem;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * Climbing-tower runs: start, checkpoint (per-platform coins), summit completion, abandon,
 * plus cosmetic skins and tutorial flags. Rewards are cosmetic currency only.
 */
@Service
@RequiredArgsConstructor
public class GameRunService {
    /** The only status a run can be played in. */
    private static final String STATUS_CLIMBING = "CLIMBING";
    /**
     * Statuses treated as "an unfinished run" when starting/abandoning. Includes the retired
     * boss statuses so runs created before the boss removal are closed cleanly.
     */
    private static final List<String> OPEN_RUN_STATUSES = List.of(STATUS_CLIMBING, "BOSS_GATE", "BOSS_ARENA");
    private static final int MAX_EVENTS_PER_BATCH = 200;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final GameAdventureCatalogService catalogService;
    private final GameProfileEconomyService economyService;
    private final GamePlayerRepository playerRepository;
    private final GameWalletRepository gameWalletRepository;
    private final GamePlaySessionRepository playSessionRepository;
    private final GamePlayEventRepository playEventRepository;
    private final ObjectMapper objectMapper;

    public CatalogResponse getCatalog() {
        return catalogService.getCatalogResponse();
    }

    @Transactional
    public ProgressResponse getProgress(UUID studentId) {
        GamePlayer player = ensurePlayer(studentId);
        return buildProgressResponse(studentId, player);
    }

    @Transactional(readOnly = true)
    public Optional<RunResponse> getActiveRun(UUID studentId) {
        return playSessionRepository
                .findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        studentId, GamePlaySession.TYPE_RUN, List.of(STATUS_CLIMBING))
                .map(this::toRunResponse);
    }

    @Transactional
    public RunResponse startRun(UUID studentId, StartRunRequest request) {
        if (request == null || request.catalogVersion() == null
                || !catalogService.getCatalogVersion().equals(request.catalogVersion())) {
            throw new ApiException(GameErrorCode.CATALOG_VERSION_MISMATCH,
                    "Expected catalogVersion=" + catalogService.getCatalogVersion());
        }

        GamePlayer player = ensurePlayer(studentId);

        String chapterId = request.chapterId() != null ? request.chapterId() : GameAdventureCatalogService.DEFAULT_CHAPTER_ID;
        ChapterSpec chapter = catalogService.findChapter(chapterId)
                .orElseThrow(() -> new ApiException(GameErrorCode.CHAPTER_LOCKED, "Unknown chapter: " + chapterId));

        List<String> unlocked = readStringList(player.getUnlockedChapterIds());
        if (!unlocked.contains(chapter.id())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Chapter not unlocked: " + chapter.id());
        }

        playSessionRepository
                .findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        studentId, GamePlaySession.TYPE_RUN, OPEN_RUN_STATUSES)
                .ifPresent(existing -> {
                    existing.setStatus("ABANDONED");
                    existing.setEndedAt(Instant.now());
                    existing.setUpdatedAt(Instant.now());
                    existing.setStateVersion(existing.getStateVersion() + 1);
                    playSessionRepository.save(existing);
                });

        long seed = Integer.toUnsignedLong(SECURE_RANDOM.nextInt());
        if (seed == 0L) seed = 1L;

        ObjectNode runState = objectMapper.createObjectNode();
        runState.put("lastSafeX", 180.0);
        runState.put("lastSafeY", chapter.groundY());
        runState.put("bestHeight", 0.0);
        runState.set("visitedPlatformIds", objectMapper.createArrayNode());

        GamePlaySession run = new GamePlaySession();
        run.setId(UUID.randomUUID());
        run.setStudentId(studentId);
        run.setSessionType(GamePlaySession.TYPE_RUN);
        run.setMode(STATUS_CLIMBING);
        run.setTargetId(chapter.id());
        run.setCatalogVersion(catalogService.getCatalogVersion());
        run.setStatus(STATUS_CLIMBING);
        run.setSeed(seed);
        run.setStateVersion(1);
        run.setStateJson(writeJson(runState));
        run.setStartedAt(Instant.now());
        run.setUpdatedAt(Instant.now());

        playSessionRepository.save(run);
        return toRunResponse(run);
    }

    @Transactional
    public CheckpointResponse recordCheckpoint(UUID studentId, UUID runId, CheckpointRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!STATUS_CLIMBING.equals(run.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Checkpoint only allowed in CLIMBING state, current=" + run.getStatus());
        }
        validateEventsBatchSize(request.events());

        ChapterSpec chapter = catalogService.findChapter(run.getTargetId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));

        GamePlayer player = ensurePlayer(studentId);
        GameWallet wallet = economyService.getOrCreateWallet(studentId);
        ObjectNode state = readStateNode(run);
        List<RewardClaimItem> platformClaims = collectPlatformCheckpoints(run.getId(), state, chapter, request.platformIds());
        int coinsDelta = economyService
                .applyRewardClaimsBatch(studentId, player, wallet, run.getId(), platformClaims, false)
                .awardedCoins();

        if (request.lastSafeX() != null) state.put("lastSafeX", request.lastSafeX());
        if (request.lastSafeY() != null) state.put("lastSafeY", request.lastSafeY());
        if (request.bestHeight() != null) {
            state.put("bestHeight", Math.max(state.path("bestHeight").asDouble(0.0), request.bestHeight()));
        }
        run.setStateJson(writeJson(state));
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        recordEvents(studentId, run.getId(), request.events());

        return new CheckpointResponse(toRunResponse(run), coinsDelta, wallet.getGoldG());
    }

    private List<RewardClaimItem> collectPlatformCheckpoints(
            UUID runId,
            ObjectNode state,
            ChapterSpec chapter,
            List<String> platformIds
    ) {
        if (platformIds == null || platformIds.isEmpty()) {
            return List.of();
        }
        Map<String, PlatformSpec> platformMap = new HashMap<>();
        for (PlatformSpec p : chapter.platforms()) {
            platformMap.put(p.id(), p);
        }
        List<String> visited = new ArrayList<>(readStringListNode(state.get("visitedPlatformIds")));
        Set<String> visitedSet = new HashSet<>(visited);
        List<RewardClaimItem> claims = new ArrayList<>();
        for (String pid : platformIds) {
            PlatformSpec spec = platformMap.get(pid);
            if (spec == null) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid platformId: " + pid);
            }
            if (visitedSet.add(pid)) {
                visited.add(pid);
                if (spec.coinReward() > 0) {
                    String claimKey = "platform:" + runId + ":" + pid;
                    claims.add(new RewardClaimItem(claimKey, "PLATFORM_COIN", spec.coinReward(), 0));
                }
            }
        }
        state.set("visitedPlatformIds", objectMapper.valueToTree(visited));
        return claims;
    }

    /**
     * Summit completion: marks the chapter completed, unlocks the next one and grants the chapter
     * reward once (idempotent per run). Accepted only when the run really reached the gate platform.
     */
    @Transactional
    public CompleteRunResponse completeRun(UUID studentId, UUID runId, CompleteRunRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!STATUS_CLIMBING.equals(run.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Complete only allowed in CLIMBING state, current=" + run.getStatus());
        }
        ChapterSpec chapter = catalogService.findChapter(run.getTargetId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));

        ObjectNode state = readStateNode(run);
        Set<String> visited = new HashSet<>(readStringListNode(state.get("visitedPlatformIds")));
        PlatformSpec gatePlatform = chapter.platforms().stream()
                .filter(p -> "checkpoint".equals(p.kind()))
                .findFirst()
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));
        if (!visited.contains(gatePlatform.id())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Summit platform was not reached");
        }

        GamePlayer player = ensurePlayer(studentId);
        GameWallet wallet = economyService.getOrCreateWallet(studentId);
        int levelBefore = player.getAccountLevel();

        String claimKey = "victory:" + run.getId();
        BatchRewardResult reward = economyService.applyRewardClaimsBatch(
                studentId, player, wallet, run.getId(),
                List.of(new RewardClaimItem(claimKey, "CHAPTER_VICTORY", chapter.victoryCoins(), chapter.victoryExp())),
                false);
        boolean awarded = reward.awardedExp() > 0 || reward.awardedCoins() > 0;

        List<String> completed = new ArrayList<>(readStringList(player.getCompletedChapterIds()));
        if (!completed.contains(chapter.id())) {
            completed.add(chapter.id());
            player.setCompletedChapterIds(writeJson(completed));
        }
        String nextChapterId = catalogService.getNextChapterId(chapter.id());
        String newlyUnlocked = null;
        if (nextChapterId != null) {
            List<String> unlocked = new ArrayList<>(readStringList(player.getUnlockedChapterIds()));
            if (!unlocked.contains(nextChapterId)) {
                unlocked.add(nextChapterId);
                player.setUnlockedChapterIds(writeJson(unlocked));
                newlyUnlocked = nextChapterId;
            }
        }
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);

        run.setStatus("COMPLETED");
        run.setMode("COMPLETED");
        run.setOutcome("summit");
        run.setEndedAt(Instant.now());
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        ProgressResponse progress = buildProgressResponse(studentId, player, wallet, null);
        return new CompleteRunResponse(
                true,
                awarded ? chapter.victoryCoins() : 0,
                awarded ? chapter.victoryExp() : 0,
                progress.level() > levelBefore,
                newlyUnlocked,
                progress);
    }

    @Transactional
    public AbandonResponse abandonRun(UUID studentId, UUID runId) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        if (!OPEN_RUN_STATUSES.contains(run.getStatus())) {
            return new AbandonResponse(true);
        }
        run.setStatus("ABANDONED");
        run.setOutcome("abandoned");
        run.setEndedAt(Instant.now());
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);
        return new AbandonResponse(true);
    }

    @Transactional
    public ProgressResponse equipSkin(UUID studentId, EquipSkinRequest request) {
        GamePlayer player = ensurePlayer(studentId);
        String skinId = request != null ? request.skinId() : null;
        if (skinId == null || catalogService.findSkin(skinId).isEmpty()) {
            throw new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Unknown skin: " + skinId);
        }
        List<String> owned = readStringList(player.getOwnedSkinIds());
        if (!owned.contains(skinId)) {
            throw new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Skin not owned: " + skinId);
        }
        player.setActiveSkinId(skinId);
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    @Transactional
    public ProgressResponse unlockSkin(UUID studentId, String skinId) {
        GamePlayer player = ensurePlayer(studentId);

        SkinSpec skin = catalogService.findSkin(skinId)
                .orElseThrow(() -> new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Unknown skin: " + skinId));

        List<String> owned = new ArrayList<>(readStringList(player.getOwnedSkinIds()));
        if (owned.contains(skin.id())) {
            return buildProgressResponse(studentId, player);
        }

        if (skin.costG() > 0) {
            GameWallet wallet = gameWalletRepository.findByStudentId(studentId).orElseThrow();
            if (wallet.getGoldG() < skin.costG()) {
                throw new ApiException(GameErrorCode.INSUFFICIENT_COINS,
                        "Need " + skin.costG() + " coins, have " + wallet.getGoldG());
            }
            economyService.applyLedgerMutation(
                    studentId, "G", -skin.costG(), "SKIN_UNLOCK", "skin:" + skin.id());
        }

        owned.add(skin.id());
        player.setOwnedSkinIds(writeJson(owned));
        player.setActiveSkinId(skin.id());
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    @Transactional
    public ProgressResponse updateTutorialFlags(UUID studentId, TutorialFlagsRequest request) {
        GamePlayer player = ensurePlayer(studentId);

        Map<String, Boolean> current = new LinkedHashMap<>(readBoolMap(player.getTutorialFlags()));
        if (request != null && request.flags() != null) {
            current.putAll(request.flags());
        }
        player.setTutorialFlags(writeJson(current));
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    // ---- Events ----

    private void validateEventsBatchSize(List<RunEventInput> events) {
        if (events != null && events.size() > MAX_EVENTS_PER_BATCH) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "Event batch exceeds max size: " + MAX_EVENTS_PER_BATCH);
        }
    }

    private void recordEvents(UUID studentId, UUID runId, List<RunEventInput> events) {
        if (events == null || events.isEmpty()) return;
        validateEventsBatchSize(events);
        int lastSeq = playEventRepository.findTopBySessionIdAndEventKindOrderBySeqDesc(runId, GamePlayEvent.KIND_RUN_EVENT)
                .map(e -> e.getSeq() != null ? e.getSeq() : 0)
                .orElse(0);
        List<GamePlayEvent> toSave = new ArrayList<>();
        Set<Integer> seenSeqs = new HashSet<>();
        Instant now = Instant.now();
        for (RunEventInput ev : events) {
            if (ev == null || ev.seq() == null || ev.eventType() == null) continue;
            if (ev.seq() <= lastSeq || !seenSeqs.add(ev.seq())) {
                continue;
            }
            GamePlayEvent entity = new GamePlayEvent();
            entity.setId(UUID.randomUUID());
            entity.setSessionId(runId);
            entity.setStudentId(studentId);
            entity.setEventKind(GamePlayEvent.KIND_RUN_EVENT);
            entity.setSeq(ev.seq());
            entity.setEventType(ev.eventType());
            entity.setPayloadJson(writeJson(ev.payload() != null ? ev.payload() : Map.of()));
            entity.setCreatedAt(now);
            toSave.add(entity);
            lastSeq = Math.max(lastSeq, ev.seq());
        }
        if (!toSave.isEmpty()) {
            playEventRepository.saveAll(toSave);
        }
    }

    // ---- Internal helpers ----

    private GamePlayer ensurePlayer(UUID studentId) {
        return playerRepository.findByStudentId(studentId)
                .orElseGet(() -> economyService.getOrCreatePlayer(studentId, null));
    }

    private GamePlaySession requireOwnedRun(UUID studentId, UUID runId) {
        return playSessionRepository.findByIdAndStudentIdAndSessionTypeForUpdate(
                        runId, studentId, GamePlaySession.TYPE_RUN)
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));
    }

    private void requireExpectedRevision(GamePlaySession run, Integer expectedRevision) {
        if (expectedRevision != null && expectedRevision != run.getStateVersion()) {
            throw new ApiException(GameErrorCode.REVISION_CONFLICT,
                    "Expected revision=" + expectedRevision + ", actual=" + run.getStateVersion());
        }
    }

    private ProgressResponse buildProgressResponse(UUID studentId, GamePlayer player) {
        GameWallet wallet = economyService.getOrCreateWallet(studentId);
        RunResponse activeRun = playSessionRepository
                .findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        studentId, GamePlaySession.TYPE_RUN, List.of(STATUS_CLIMBING))
                .map(this::toRunResponse)
                .orElse(null);
        return buildProgressResponse(studentId, player, wallet, activeRun);
    }

    private ProgressResponse buildProgressResponse(
            UUID studentId, GamePlayer player, GameWallet wallet, RunResponse activeRun) {
        return new ProgressResponse(
                studentId,
                TenantContext.getTenantIdOrNull(),
                catalogService.getCatalogVersion(),
                wallet.getGoldG(),
                wallet.getDiamonds(),
                player.getAccountXp(),
                player.getAccountLevel(),
                readStringList(player.getUnlockedChapterIds()),
                readStringList(player.getCompletedChapterIds()),
                readStringList(player.getOwnedSkinIds()),
                player.getActiveSkinId(),
                readBoolMap(player.getTutorialFlags()),
                activeRun,
                player.getVersion()
        );
    }

    private RunResponse toRunResponse(GamePlaySession run) {
        ObjectNode state = readStateNode(run);
        long runSeed = run.getSeed() != null ? run.getSeed() : 1L;
        return new RunResponse(
                run.getId(),
                run.getTargetId(),
                run.getCatalogVersion(),
                run.getStatus(),
                STATUS_CLIMBING,
                runSeed,
                state.path("lastSafeX").asDouble(180.0),
                state.path("lastSafeY").asDouble(0.0),
                state.path("bestHeight").asDouble(0.0),
                readStringListNode(state.get("visitedPlatformIds")),
                run.getStateVersion(),
                run.getStartedAt()
        );
    }

    private ObjectNode readStateNode(GamePlaySession session) {
        try {
            JsonNode node = objectMapper.readTree(session.getStateJson() != null ? session.getStateJson() : "{}");
            return node.isObject() ? (ObjectNode) node : objectMapper.createObjectNode();
        } catch (Exception e) {
            throw new IllegalStateException("JSON state deserialization failed", e);
        }
    }

    private List<String> readStringListNode(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        return objectMapper.convertValue(node, new TypeReference<>() {});
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("JSON list deserialization failed", e);
        }
    }

    private Map<String, Boolean> readBoolMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("JSON map deserialization failed", e);
        }
    }
}
