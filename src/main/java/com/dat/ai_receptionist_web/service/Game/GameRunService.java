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

@Service
@RequiredArgsConstructor
public class GameRunService {
    private static final List<String> ACTIVE_RUN_STATUSES = List.of("CLIMBING", "BOSS_GATE", "BOSS_ARENA");
    private static final double MIN_PLAUSIBLE_BOSS_CLEAR_SEC = 4.0;
    private static final double MAX_PLAUSIBLE_BOSS_CLEAR_SEC = 3600.0;
    private static final int MAX_EVENTS_PER_BATCH = 200;
    private static final double MIN_ULTIMATE_CAST_INTERVAL_SEC = 1.0;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final GameAdventureCatalogService catalogService;
    private final GamePhysicalStatAdapter statAdapter;
    private final GameProfileEconomyService economyService;
    private final GamePlayerRepository playerRepository;
    private final GameWalletRepository gameWalletRepository;
    private final GamePlaySessionRepository playSessionRepository;
    private final GamePlayEventRepository playEventRepository;
    private final ObjectMapper objectMapper;

    private record EmbeddedSkillOffer(
            UUID offerId,
            String sourceType,
            String sourceId,
            long seed,
            List<UpgradeOptionDto> choices,
            String status,
            String selectedOptionId,
            Instant createdAt,
            Instant resolvedAt
    ) {}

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
                        studentId, GamePlaySession.TYPE_RUN, ACTIVE_RUN_STATUSES)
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
                        studentId, GamePlaySession.TYPE_RUN, ACTIVE_RUN_STATUSES)
                .ifPresent(existing -> {
                    existing.setStatus("ABANDONED");
                    existing.setEndedAt(Instant.now());
                    existing.setUpdatedAt(Instant.now());
                    existing.setStateVersion(existing.getStateVersion() + 1);
                    playSessionRepository.save(existing);
                });

        PhysicalSnapshotDto snapshot = statAdapter.loadPhysicalSnapshot(studentId);
        CombatStatsDto combatStats = statAdapter.mapToCombatStats(snapshot);
        RunBuildDto initialBuild = catalogService.createInitialBuild(combatStats.maxHp());

        long seed = Integer.toUnsignedLong(SECURE_RANDOM.nextInt());
        if (seed == 0L) seed = 1L;

        ObjectNode runState = objectMapper.createObjectNode();
        runState.put("gateUnlocked", false);
        runState.put("lastSafeX", 180.0);
        runState.put("lastSafeY", chapter.groundY());
        runState.put("bestHeight", 0.0);
        runState.set("visitedPlatformIds", objectMapper.createArrayNode());
        runState.set("collectedSealIds", objectMapper.createArrayNode());
        runState.set("bossLootClaimedThresholds", objectMapper.createArrayNode());
        runState.set("physicalSnapshot", objectMapper.valueToTree(snapshot));
        runState.set("combatStats", objectMapper.valueToTree(combatStats));
        runState.set("climbingBuild", objectMapper.valueToTree(initialBuild));
        runState.set("activeBuild", objectMapper.valueToTree(initialBuild));

        GamePlaySession run = new GamePlaySession();
        run.setId(UUID.randomUUID());
        run.setStudentId(studentId);
        run.setSessionType(GamePlaySession.TYPE_RUN);
        run.setMode("CLIMBING");
        run.setTargetId(chapter.id());
        run.setCatalogVersion(catalogService.getCatalogVersion());
        run.setStatus("CLIMBING");
        run.setSeed(seed);
        run.setStateVersion(1);
        run.setStateJson(writeJson(runState));
        run.setSkillOffersJson("[]");
        run.setStartedAt(Instant.now());
        run.setUpdatedAt(Instant.now());

        playSessionRepository.save(run);
        return toRunResponse(run);
    }

    @Transactional
    public CheckpointResponse recordCheckpoint(UUID studentId, UUID runId, CheckpointRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!"CLIMBING".equals(run.getStatus())) {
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

    @Transactional
    public OfferResponse requestOffer(UUID studentId, UUID runId, RequestOfferRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        String sourceType = request.sourceType();
        String sourceId = request.sourceId();
        if (sourceType == null || sourceId == null || sourceId.isBlank()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Missing sourceType or sourceId");
        }

        List<EmbeddedSkillOffer> offers = new ArrayList<>(readOffers(run.getSkillOffersJson()));
        for (EmbeddedSkillOffer existing : offers) {
            if (sourceType.equals(existing.sourceType()) && sourceId.equals(existing.sourceId())) {
                return toOfferResponse(existing, run.getStateVersion());
            }
        }

        ChapterSpec chapter = catalogService.findChapter(run.getTargetId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));

        ObjectNode state = readStateNode(run);
        boolean prioritizeTechniques = false;
        if ("climb_seal".equals(sourceType)) {
            if (!"CLIMBING".equals(run.getStatus())) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "climb_seal requires CLIMBING state");
            }
            int sealIdx = -1;
            for (int i = 0; i < chapter.seals().size(); i++) {
                if (chapter.seals().get(i).id().equals(sourceId)) {
                    sealIdx = i;
                    prioritizeTechniques = chapter.seals().get(i).preferTechnique() || i < 2;
                    break;
                }
            }
            if (sealIdx < 0) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid sealId: " + sourceId);
            }
            List<String> collectedSeals = new ArrayList<>(readStringListNode(state.get("collectedSealIds")));
            if (!collectedSeals.contains(sourceId)) {
                collectedSeals.add(sourceId);
                state.set("collectedSealIds", objectMapper.valueToTree(collectedSeals));
            }
        } else if ("boss_loot".equals(sourceType)) {
            if (!"BOSS_ARENA".equals(run.getStatus())) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "boss_loot requires BOSS_ARENA state");
            }
            prioritizeTechniques = false;
        } else {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid sourceType: " + sourceType);
        }

        RunBuildDto activeBuild = readNodeAs(state.get("activeBuild"), RunBuildDto.class);
        long runSeed = run.getSeed() != null ? run.getSeed() : 1L;
        long offerSeed = Integer.toUnsignedLong((int) (runSeed ^ sourceId.hashCode() ^ sourceType.hashCode()));
        List<UpgradeOptionDto> choices = catalogService.generateUpgradeChoices(offerSeed, activeBuild, prioritizeTechniques);

        EmbeddedSkillOffer offer = new EmbeddedSkillOffer(
                UUID.randomUUID(), sourceType, sourceId, offerSeed, choices, "PENDING", null, Instant.now(), null);
        offers.add(offer);

        run.setStateJson(writeJson(state));
        run.setSkillOffersJson(writeJson(offers));
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        return toOfferResponse(offer, run.getStateVersion());
    }

    @Transactional
    public RunResponse selectOffer(UUID studentId, UUID runId, UUID offerId, SelectOfferRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        List<EmbeddedSkillOffer> offers = new ArrayList<>(readOffers(run.getSkillOffersJson()));
        int idx = -1;
        for (int i = 0; i < offers.size(); i++) {
            if (offerId.equals(offers.get(i).offerId())) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            throw new ApiException(GameErrorCode.INVALID_SKILL_CHOICE, "Offer not found");
        }
        EmbeddedSkillOffer offer = offers.get(idx);
        if (!"PENDING".equals(offer.status())) {
            throw new ApiException(GameErrorCode.OFFER_ALREADY_SELECTED);
        }

        List<UpgradeOptionDto> choices = offer.choices() != null ? offer.choices() : List.of();
        boolean validChoice = request.optionId() != null
                && choices.stream().anyMatch(c -> c.id().equals(request.optionId()));
        if (!validChoice) {
            throw new ApiException(GameErrorCode.INVALID_SKILL_CHOICE, "Option not in offer choices: " + request.optionId());
        }

        ObjectNode state = readStateNode(run);
        RunBuildDto currentBuild = readNodeAs(state.get("activeBuild"), RunBuildDto.class);
        RunBuildDto nextBuild = catalogService.applyUpgradeChoice(currentBuild, offer.offerId().toString(), choices, request.optionId());

        EmbeddedSkillOffer resolved = new EmbeddedSkillOffer(
                offer.offerId(), offer.sourceType(), offer.sourceId(), offer.seed(),
                offer.choices(), "SELECTED", request.optionId(), offer.createdAt(), Instant.now());
        offers.set(idx, resolved);

        state.set("activeBuild", objectMapper.valueToTree(nextBuild));
        if ("CLIMBING".equals(run.getStatus())) {
            state.set("climbingBuild", objectMapper.valueToTree(nextBuild));
        }
        run.setStateJson(writeJson(state));
        run.setSkillOffersJson(writeJson(offers));
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        return toRunResponse(run);
    }

    @Transactional
    public RunResponse enterBossGate(UUID studentId, UUID runId, BossGateRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!"CLIMBING".equals(run.getStatus()) && !"BOSS_GATE".equals(run.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Cannot enter boss gate from state=" + run.getStatus());
        }

        ObjectNode state = readStateNode(run);
        state.set("climbingBuild", state.get("activeBuild"));
        state.put("gateUnlocked", true);

        run.setStateJson(writeJson(state));
        run.setStatus("BOSS_GATE");
        run.setMode("BOSS_GATE");
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        return toRunResponse(run);
    }

    @Transactional
    public BossAttemptResponse startBossAttempt(UUID studentId, UUID runId, StartBossAttemptRequest request) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        ObjectNode runState = readStateNode(run);
        boolean gateUnlocked = runState.path("gateUnlocked").asBoolean(false);
        if (!gateUnlocked || (!"BOSS_GATE".equals(run.getStatus()) && !"BOSS_ARENA".equals(run.getStatus()))) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Boss gate must be unlocked before starting a boss attempt");
        }

        GamePlayer player = ensurePlayer(studentId);
        String ultimateId = request.equippedUltimateId() != null && !request.equippedUltimateId().isBlank()
                ? request.equippedUltimateId()
                : player.getEquippedUltimateId();

        List<String> ownedUltimates = readStringList(player.getOwnedUltimateIds());
        if (!ownedUltimates.contains(ultimateId)) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Ultimate not owned: " + ultimateId);
        }

        runState.set("activeBuild", runState.get("climbingBuild"));
        runState.set("bossLootClaimedThresholds", objectMapper.createArrayNode());

        List<String> resolvedLoadout = resolveAndValidateLoadout(
                player,
                readNodeAs(runState.get("climbingBuild"), RunBuildDto.class),
                request != null ? request.loadout() : null
        );

        ObjectNode attemptState = objectMapper.createObjectNode();
        attemptState.put("equippedUltimateId", ultimateId);
        attemptState.set("equippedLoadout", objectMapper.valueToTree(resolvedLoadout));
        attemptState.put("verificationStatus", "PENDING");
        attemptState.put("rewardCoins", 0);
        attemptState.put("rewardExp", 0);
        attemptState.set("ultimateCasts", objectMapper.createArrayNode());
        attemptState.set("bossLootThresholds", objectMapper.createArrayNode());

        GamePlaySession attempt = new GamePlaySession();
        attempt.setId(UUID.randomUUID());
        attempt.setStudentId(studentId);
        attempt.setSessionType(GamePlaySession.TYPE_BOSS_ATTEMPT);
        attempt.setParentSessionId(run.getId());
        attempt.setTargetId(run.getTargetId());
        attempt.setCatalogVersion(run.getCatalogVersion());
        attempt.setStatus("IN_PROGRESS");
        attempt.setStateJson(writeJson(attemptState));
        attempt.setStartedAt(Instant.now());
        attempt.setUpdatedAt(Instant.now());
        playSessionRepository.save(attempt);

        run.setStateJson(writeJson(runState));
        run.setActiveChildSessionId(attempt.getId());
        run.setStatus("BOSS_ARENA");
        run.setMode("BOSS_ARENA");
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        return new BossAttemptResponse(
                attempt.getId(),
                run.getId(),
                attempt.getTargetId(),
                ultimateId,
                attempt.getStatus(),
                run.getStateVersion(),
                attempt.getStartedAt(),
                resolvedLoadout
        );
    }

    @Transactional
    public BossFinishResponse finishBossAttempt(
            UUID studentId,
            UUID runId,
            UUID attemptId,
            FinishBossAttemptRequest request
    ) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        GamePlayer player = ensurePlayer(studentId);
        GameWallet wallet = economyService.getOrCreateWallet(studentId);
        GamePlaySession attempt = playSessionRepository
                .findByIdAndStudentIdAndSessionTypeAndParentSessionId(
                        attemptId, studentId, GamePlaySession.TYPE_BOSS_ATTEMPT, runId)
                .orElseGet(() -> {
                    ObjectNode initState = objectMapper.createObjectNode();
                    initState.put("equippedUltimateId", player.getEquippedUltimateId());
                    initState.put("verificationStatus", "PENDING");
                    initState.put("rewardCoins", 0);
                    initState.put("rewardExp", 0);
                    GamePlaySession created = new GamePlaySession();
                    created.setId(attemptId != null ? attemptId : UUID.randomUUID());
                    created.setStudentId(studentId);
                    created.setSessionType(GamePlaySession.TYPE_BOSS_ATTEMPT);
                    created.setParentSessionId(run.getId());
                    created.setTargetId(run.getTargetId());
                    created.setCatalogVersion(run.getCatalogVersion());
                    created.setStatus("IN_PROGRESS");
                    created.setStateJson(writeJson(initState));
                    created.setStartedAt(Instant.now());
                    created.setUpdatedAt(Instant.now());
                    return created;
                });

        if (!"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Boss attempt already finished: " + attempt.getStatus());
        }

        String outcome = request.outcome() != null ? request.outcome().toLowerCase() : "";
        if (!"victory".equals(outcome) && !"defeat".equals(outcome)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid outcome: " + outcome);
        }

        ChapterSpec chapter = catalogService.findChapter(run.getTargetId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));
        ObjectNode runState = readStateNode(run);
        List<RewardClaimItem> pendingClaims = new ArrayList<>(
                collectPlatformCheckpoints(run.getId(), runState, chapter, request.platformIds()));
        CombatStatsDto combatStats = readNodeAs(runState.get("combatStats"), CombatStatsDto.class);
        RunBuildDto activeBuild = readNodeAs(runState.get("activeBuild"), RunBuildDto.class);

        if (request.collectedSealIds() != null && !request.collectedSealIds().isEmpty()) {
            Set<String> validSealIds = new HashSet<>();
            for (SealSpec seal : chapter.seals()) {
                validSealIds.add(seal.id());
            }
            List<String> collectedSeals = new ArrayList<>(readStringListNode(runState.get("collectedSealIds")));
            boolean sealsUpdated = false;
            for (String sealId : request.collectedSealIds()) {
                if (validSealIds.contains(sealId) && !collectedSeals.contains(sealId)) {
                    collectedSeals.add(sealId);
                    sealsUpdated = true;
                }
            }
            if (sealsUpdated) {
                runState.set("collectedSealIds", objectMapper.valueToTree(collectedSeals));
            }
        }

        if (request.offerSelections() != null && !request.offerSelections().isEmpty()) {
            RunBuildDto baseBuild = readNodeAs(runState.get("climbingBuild"), RunBuildDto.class);
            RunBuildDto reconstructed = baseBuild;
            long runSeed = run.getSeed() != null ? run.getSeed() : 1L;
            for (OfferSelectionInput sel : request.offerSelections()) {
                if (sel == null || sel.sourceType() == null || sel.sourceId() == null || sel.sourceId().isBlank()) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid offerSelection");
                }
                boolean prioritizeTechniques = false;
                if ("climb_seal".equals(sel.sourceType())) {
                    int sealIdx = -1;
                    for (int i = 0; i < chapter.seals().size(); i++) {
                        if (chapter.seals().get(i).id().equals(sel.sourceId())) {
                            sealIdx = i;
                            prioritizeTechniques = chapter.seals().get(i).preferTechnique() || i < 2;
                            break;
                        }
                    }
                    if (sealIdx < 0) {
                        throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid sealId: " + sel.sourceId());
                    }
                } else if (!"boss_loot".equals(sel.sourceType())) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid sourceType: " + sel.sourceType());
                }

                long offerSeed = Integer.toUnsignedLong(
                        (int) (runSeed ^ sel.sourceId().hashCode() ^ sel.sourceType().hashCode()));
                List<UpgradeOptionDto> choices = catalogService.generateUpgradeChoices(
                        offerSeed, baseBuild, prioritizeTechniques);
                boolean validChoice = sel.optionId() != null
                        && choices.stream().anyMatch(c -> c.id().equals(sel.optionId()));
                if (!validChoice) {
                    throw new ApiException(GameErrorCode.INVALID_SKILL_CHOICE,
                            "Option not in offer choices: " + sel.optionId());
                }
                reconstructed = catalogService.applyUpgradeChoice(
                        reconstructed, sel.sourceType() + ":" + sel.sourceId(), choices, sel.optionId());
            }
            activeBuild = reconstructed;
            runState.set("activeBuild", objectMapper.valueToTree(activeBuild));
        }

        boolean playerDirty = false;
        if (request.tutorialFlags() != null && !request.tutorialFlags().isEmpty()) {
            Map<String, Boolean> currentFlags = new LinkedHashMap<>(readBoolMap(player.getTutorialFlags()));
            currentFlags.putAll(request.tutorialFlags());
            player.setTutorialFlags(writeJson(currentFlags));
            player.setUpdatedAt(Instant.now());
            playerDirty = true;
        }

        recordEvents(studentId, run.getId(), request.events());

        ObjectNode attemptState = readStateNode(attempt);
        String equippedUltimateId = attemptState.path("equippedUltimateId").asText(player.getEquippedUltimateId());
        if (request.clockSec() != null) attemptState.put("clockSec", request.clockSec());
        if (request.damageDone() != null) attemptState.put("damageDone", request.damageDone());
        attemptState.set("ultimateCasts", objectMapper.valueToTree(request.ultimateCasts() != null ? request.ultimateCasts() : List.of()));
        attemptState.set("bossLootThresholds", objectMapper.valueToTree(request.bossLootClaimedThresholds() != null ? request.bossLootClaimedThresholds() : List.of()));

        attempt.setOutcome(outcome);
        attempt.setEndedAt(Instant.now());
        attempt.setUpdatedAt(Instant.now());

        if ("defeat".equals(outcome)) {
            if (!pendingClaims.isEmpty()) {
                economyService.applyRewardClaimsBatch(
                        studentId, player, wallet, run.getId(), pendingClaims, false);
            }
            if (playerDirty) {
                playerRepository.save(player);
            }
            attempt.setStatus("DEFEAT");
            attemptState.put("verificationStatus", "VERIFIED");
            attemptState.put("verificationReason", "DEFEAT_RECORDED");
            attempt.setStateJson(writeJson(attemptState));
            playSessionRepository.save(attempt);

            runState.set("activeBuild", runState.get("climbingBuild"));
            runState.set("bossLootClaimedThresholds", objectMapper.createArrayNode());
            run.setStateJson(writeJson(runState));
            run.setActiveChildSessionId(null);
            run.setStatus("BOSS_GATE");
            run.setMode("BOSS_GATE");
            run.setStateVersion(run.getStateVersion() + 1);
            run.setUpdatedAt(Instant.now());
            playSessionRepository.save(run);

            ProgressResponse progress = buildProgressResponse(studentId, player, wallet, toRunResponse(run));
            return new BossFinishResponse(
                    true, "DEFEAT_RECORDED", "defeat",
                    0, 0,
                    progress.coins(), progress.exp(), progress.level(), false,
                    null, progress
            );
        }

        // Layer 2: Victory Anti-Cheat Verification
        String rejectionReason = verifyVictorySubmission(chapter, player, combatStats, activeBuild, equippedUltimateId, request);
        if (rejectionReason != null) {
            if (playerDirty) {
                playerRepository.save(player);
            }
            attempt.setStatus("REJECTED");
            attemptState.put("verificationStatus", "REJECTED");
            attemptState.put("verificationReason", rejectionReason);
            attemptState.put("rewardCoins", 0);
            attemptState.put("rewardExp", 0);
            attempt.setStateJson(writeJson(attemptState));
            playSessionRepository.save(attempt);
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, rejectionReason);
        }

        // Layer 3: Server-authoritative reward computation + single-pass batch ledger commit
        int rewardCoins = chapter.victoryCoins();
        int rewardExp = chapter.victoryExp();
        String victoryClaimKey = "victory:" + run.getId() + ":" + attempt.getId();
        pendingClaims.add(new RewardClaimItem(victoryClaimKey, "BOSS_VICTORY", rewardCoins, rewardExp));

        int levelBefore = player.getAccountLevel();
        BatchRewardResult rewardResult = economyService.applyRewardClaimsBatch(
                studentId, player, wallet, run.getId(), pendingClaims, false);
        boolean awarded = rewardResult.awardedExp() > 0 || rewardResult.awardedCoins() > 0;

        attempt.setStatus("VICTORY");
        attemptState.put("verificationStatus", "VERIFIED");
        attemptState.put("verificationReason", "OK");
        attemptState.put("rewardCoins", awarded ? rewardCoins : 0);
        attemptState.put("rewardExp", awarded ? rewardExp : 0);
        attempt.setStateJson(writeJson(attemptState));
        playSessionRepository.save(attempt);

        List<String> completed = new ArrayList<>(readStringList(player.getCompletedChapterIds()));
        if (!completed.contains(chapter.id())) {
            completed.add(chapter.id());
            player.setCompletedChapterIds(writeJson(completed));
        }
        if (player.getUnlockedLoadoutSlots() < 3 && !completed.isEmpty()) {
            player.setUnlockedLoadoutSlots(3);
        }

        String nextChapterId = catalogService.getNextChapterId(chapter.id());
        String newlyUnlockedChapterId = null;
        if (nextChapterId != null) {
            List<String> unlocked = new ArrayList<>(readStringList(player.getUnlockedChapterIds()));
            if (!unlocked.contains(nextChapterId)) {
                unlocked.add(nextChapterId);
                player.setUnlockedChapterIds(writeJson(unlocked));
                newlyUnlockedChapterId = nextChapterId;
            }
        }
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);

        run.setStateJson(writeJson(runState));
        run.setStatus("COMPLETED");
        run.setMode("VICTORY");
        run.setOutcome("victory");
        run.setActiveChildSessionId(null);
        run.setEndedAt(Instant.now());
        run.setStateVersion(run.getStateVersion() + 1);
        run.setUpdatedAt(Instant.now());
        playSessionRepository.save(run);

        ProgressResponse progress = buildProgressResponse(studentId, player, wallet, null);
        boolean leveledUp = progress.level() > levelBefore;

        return new BossFinishResponse(
                true,
                "OK",
                "victory",
                awarded ? rewardCoins : 0,
                awarded ? rewardExp : 0,
                progress.coins(),
                progress.exp(),
                progress.level(),
                leveledUp,
                newlyUnlockedChapterId,
                progress
        );
    }

    @Transactional
    public AbandonResponse abandonRun(UUID studentId, UUID runId) {
        GamePlaySession run = requireOwnedRun(studentId, runId);
        if (!ACTIVE_RUN_STATUSES.contains(run.getStatus())) {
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
    public ProgressResponse equipLoadout(UUID studentId, EquipLoadoutRequest request) {
        GamePlayer player = ensurePlayer(studentId);
        RunBuildDto climbingBuild = playSessionRepository
                .findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        studentId, GamePlaySession.TYPE_RUN, ACTIVE_RUN_STATUSES)
                .map(run -> readNodeAs(readStateNode(run).get("climbingBuild"), RunBuildDto.class))
                .orElse(null);

        List<String> requested = request != null ? request.techniqueIds() : null;
        if (requested == null || requested.isEmpty()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Loadout must contain at least 1 technique");
        }
        List<String> validated = resolveAndValidateLoadout(player, climbingBuild, requested);
        player.setEquippedLoadout(writeJson(validated));
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    @Transactional
    public ProgressResponse equipUltimate(UUID studentId, EquipUltimateRequest request) {
        GamePlayer player = ensurePlayer(studentId);

        String ultimateId = request != null ? request.ultimateId() : null;
        if (ultimateId == null || catalogService.findUltimate(ultimateId).isEmpty()) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Unknown ultimate: " + ultimateId);
        }
        List<String> owned = readStringList(player.getOwnedUltimateIds());
        if (!owned.contains(ultimateId)) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Ultimate not owned: " + ultimateId);
        }

        player.setEquippedUltimateId(ultimateId);
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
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

    private static final Map<String, Integer> TECHNIQUE_GOLD_PRICES = Map.of(
            "side", 300,
            "slide", 400,
            "glide_axe", 500,
            "axe_kick", 600
    );

    private static final Map<String, Integer> TECHNIQUE_DIAMOND_PRICES = Map.of(
            "heel_hook", 40,
            "spin", 60
    );

    @Transactional
    public ProgressResponse purchaseTechnique(UUID studentId, String techniqueId, String idempotencyKey) {
        GamePlayer player = ensurePlayer(studentId);
        String tid = "shot".equals(techniqueId) ? "tolo" : techniqueId;
        catalogService.findTechnique(tid)
                .orElseThrow(() -> new ApiException(GameErrorCode.INVALID_SKILL_CHOICE, "Unknown technique: " + tid));

        List<String> owned = new ArrayList<>(readOwnedTechniques(player));
        if (owned.contains(tid)) {
            return buildProgressResponse(studentId, player);
        }

        if ("combo".equals(tid)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Event-only technique cannot be purchased");
        }

        GameWallet wallet = gameWalletRepository.findByStudentIdForUpdate(studentId)
                .orElseGet(() -> gameWalletRepository.findByStudentId(studentId).orElseThrow());

        if (TECHNIQUE_GOLD_PRICES.containsKey(tid)) {
            int price = TECHNIQUE_GOLD_PRICES.get(tid);
            if (wallet.getGoldG() < price) {
                throw new ApiException(GameErrorCode.INSUFFICIENT_COINS,
                        "Need " + price + " gold, have " + wallet.getGoldG());
            }
            String ref = "tech:" + tid + (idempotencyKey != null && !idempotencyKey.isBlank() ? ":" + idempotencyKey : "");
            economyService.applyLedgerMutation(studentId, "G", -price, "TECHNIQUE_PURCHASE", ref);
        } else if (TECHNIQUE_DIAMOND_PRICES.containsKey(tid)) {
            int price = TECHNIQUE_DIAMOND_PRICES.get(tid);
            if (wallet.getDiamonds() < price) {
                throw new ApiException(GameErrorCode.INSUFFICIENT_COINS,
                        "Need " + price + " diamonds, have " + wallet.getDiamonds());
            }
            wallet.setDiamonds(wallet.getDiamonds() - price);
            gameWalletRepository.save(wallet);
        }

        owned.add(tid);
        player.setOwnedTechniqueIds(writeJson(owned));
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    private List<String> readOwnedTechniques(GamePlayer player) {
        Set<String> set = new LinkedHashSet<>();
        set.add("tolo");
        set.add("bande");
        for (String id : readStringList(player.getOwnedTechniqueIds())) {
            set.add("shot".equals(id) ? "tolo" : id);
        }
        for (String id : readLoadout(player)) {
            set.add(id);
        }
        return new ArrayList<>(set);
    }

    @Transactional
    public ProgressResponse updateTutorialFlags(UUID studentId, TutorialFlagsRequest request) {
        GamePlayer player = ensurePlayer(studentId);

        Map<String, Boolean> current = new LinkedHashMap<>(readBoolMap(player.getTutorialFlags()));
        if (request != null && request.flags() != null) {
            current.putAll(request.flags());
        }
        player.setTutorialFlags(writeJson(current));
        if (Boolean.TRUE.equals(current.get("bossPracticeDone")) && player.getUnlockedLoadoutSlots() < 2) {
            player.setUnlockedLoadoutSlots(2);
        }
        player.setUpdatedAt(Instant.now());
        playerRepository.save(player);
        return buildProgressResponse(studentId, player);
    }

    // ---- Verification Helpers ----

    private String verifyVictorySubmission(
            ChapterSpec chapter,
            GamePlayer player,
            CombatStatsDto combatStats,
            RunBuildDto activeBuild,
            String equippedUltimateId,
            FinishBossAttemptRequest req
    ) {
        if (req.clockSec() == null || !Double.isFinite(req.clockSec())
                || req.clockSec() < MIN_PLAUSIBLE_BOSS_CLEAR_SEC
                || req.clockSec() > MAX_PLAUSIBLE_BOSS_CLEAR_SEC) {
            return "IMPLAUSIBLE_CLOCK_SEC";
        }

        int bossMaxHp = chapter.boss().maxHp();
        if (req.damageDone() == null || !Double.isFinite(req.damageDone()) || req.damageDone() < bossMaxHp) {
            return "INSUFFICIENT_DAMAGE_FOR_VICTORY";
        }

        List<String> ownedUltimates = readStringList(player.getOwnedUltimateIds());
        List<UltimateCastInput> casts = req.ultimateCasts() != null ? req.ultimateCasts() : List.of();
        int maxPlausibleCasts = Math.max(1, (int) Math.floor(req.clockSec() / 3.0) + 1);
        if (casts.size() > maxPlausibleCasts) {
            return "EXCESSIVE_ULTIMATE_CASTS";
        }
        Set<String> seenCastIds = new HashSet<>();
        List<Double> seenCastClocks = new ArrayList<>();
        double maxUltDamageTotal = 0.0;
        for (UltimateCastInput cast : casts) {
            if (cast == null) {
                return "INVALID_ULTIMATE_CAST";
            }
            if (cast.castId() != null && !cast.castId().isBlank()) {
                if (!seenCastIds.add(cast.castId().trim())) {
                    return "DUPLICATE_ULTIMATE_CAST";
                }
            }
            if (cast.clockSec() != null) {
                if (!Double.isFinite(cast.clockSec()) || cast.clockSec() < 0.0 || cast.clockSec() > req.clockSec() + 0.5) {
                    return "IMPLAUSIBLE_ULTIMATE_TIMESTAMP";
                }
                for (Double prevClock : seenCastClocks) {
                    if (Math.abs(prevClock - cast.clockSec()) < MIN_ULTIMATE_CAST_INTERVAL_SEC) {
                        return "DUPLICATE_ULTIMATE_CAST";
                    }
                }
                seenCastClocks.add(cast.clockSec());
            }
            String ultId = cast.ultimateId();
            if (ultId == null || !ownedUltimates.contains(ultId) || !ultId.equals(equippedUltimateId)) {
                return "UNOWNED_OR_MISMATCHED_ULTIMATE";
            }
            int expectedSingleUlt = catalogService.computeUltimateDamage(
                    ultId, activeBuild.powerMult(), combatStats.damageMult());
            if (cast.damage() != null && cast.damage() > expectedSingleUlt * 1.25) {
                return "IMPLAUSIBLE_ULTIMATE_DAMAGE";
            }
            maxUltDamageTotal += expectedSingleUlt * 1.25;
        }

        double maxBaseDps = 65.0;
        double effectiveDps = maxBaseDps * combatStats.damageMult() * activeBuild.powerMult()
                / Math.max(0.4, activeBuild.rateMult() * combatStats.cadenceMult());
        double maxPlausibleDamage = (effectiveDps * req.clockSec()) + maxUltDamageTotal + 250.0;

        if (req.damageDone() > maxPlausibleDamage) {
            return "IMPLAUSIBLE_DAMAGE_OUTPUT";
        }

        if (req.bossLootClaimedThresholds() != null) {
            List<Double> validThresholds = chapter.boss().lootThresholds();
            for (Double t : req.bossLootClaimedThresholds()) {
                boolean match = validThresholds.stream().anyMatch(vt -> Math.abs(vt - t) < 0.01);
                if (!match) {
                    return "INVALID_BOSS_LOOT_THRESHOLD";
                }
            }
        }

        return null;
    }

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

    // ---- Internal Helpers ----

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
                        studentId, GamePlaySession.TYPE_RUN, ACTIVE_RUN_STATUSES)
                .map(this::toRunResponse)
                .orElse(null);
        return buildProgressResponse(studentId, player, wallet, activeRun);
    }

    private ProgressResponse buildProgressResponse(
            UUID studentId, GamePlayer player, GameWallet wallet, RunResponse activeRun) {
        PhysicalSnapshotDto snapshot = statAdapter.loadPhysicalSnapshot(studentId);
        CombatStatsDto combatStats = statAdapter.mapToCombatStats(snapshot);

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
                readOwnedTechniques(player),
                readStringList(player.getOwnedUltimateIds()),
                player.getEquippedUltimateId(),
                readStringList(player.getOwnedSkinIds()),
                player.getActiveSkinId(),
                readBoolMap(player.getTutorialFlags()),
                snapshot,
                combatStats,
                activeRun,
                player.getVersion(),
                readLoadout(player),
                Math.max(2, Math.min(2, player.getUnlockedLoadoutSlots()))
        );
    }

    private List<String> readLoadout(GamePlayer player) {
        List<String> raw = readStringList(player.getEquippedLoadout());
        List<String> normalized = new ArrayList<>();
        for (String id : raw) {
            String mapped = "shot".equals(id) ? "tolo" : id;
            if (catalogService.findTechnique(mapped).isPresent() && !normalized.contains(mapped)) {
                normalized.add(mapped);
            }
        }
        if (normalized.isEmpty()) {
            normalized.add("tolo");
        }
        int cap = Math.max(1, Math.min(3, player.getUnlockedLoadoutSlots()));
        return normalized.size() > cap ? new ArrayList<>(normalized.subList(0, cap)) : normalized;
    }

    private List<String> resolveAndValidateLoadout(
            GamePlayer player,
            RunBuildDto climbingBuild,
            List<String> requested
    ) {
        int maxSlots = Math.max(1, Math.min(3, player.getUnlockedLoadoutSlots()));
        if (requested == null || requested.isEmpty()) {
            return readLoadout(player);
        }
        if (requested.size() > maxSlots) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "Loadout exceeds unlocked slots (" + maxSlots + ")");
        }
        Set<String> owned = new LinkedHashSet<>();
        owned.add("tolo");
        if (climbingBuild != null && climbingBuild.techniques() != null) {
            for (String tid : climbingBuild.techniques()) {
                owned.add("shot".equals(tid) ? "tolo" : tid);
            }
        }
        owned.addAll(readLoadout(player));

        List<String> out = new ArrayList<>();
        for (String rawId : requested) {
            if (rawId == null || rawId.isBlank()) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid technique ID in loadout");
            }
            String tid = "shot".equals(rawId) ? "tolo" : rawId;
            if (catalogService.findTechnique(tid).isEmpty()) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Unknown technique: " + rawId);
            }
            if (!owned.contains(tid)) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Technique not owned: " + tid);
            }
            if (out.contains(tid)) {
                throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Duplicate technique in loadout: " + tid);
            }
            out.add(tid);
        }
        return out;
    }

    private RunResponse toRunResponse(GamePlaySession run) {
        ObjectNode state = readStateNode(run);
        long runSeed = run.getSeed() != null ? run.getSeed() : 1L;
        return new RunResponse(
                run.getId(),
                run.getTargetId(),
                run.getCatalogVersion(),
                run.getStatus(),
                run.getMode() != null ? run.getMode() : run.getStatus(),
                runSeed,
                state.path("gateUnlocked").asBoolean(false),
                state.path("lastSafeX").asDouble(180.0),
                state.path("lastSafeY").asDouble(0.0),
                state.path("bestHeight").asDouble(0.0),
                readStringListNode(state.get("visitedPlatformIds")),
                readStringListNode(state.get("collectedSealIds")),
                readDoubleListNode(state.get("bossLootClaimedThresholds")),
                readNodeAs(state.get("physicalSnapshot"), PhysicalSnapshotDto.class),
                readNodeAs(state.get("combatStats"), CombatStatsDto.class),
                readNodeAs(state.get("climbingBuild"), RunBuildDto.class),
                readNodeAs(state.get("activeBuild"), RunBuildDto.class),
                run.getActiveChildSessionId(),
                run.getStateVersion(),
                run.getStartedAt(),
                generatePregeneratedOffers(run, state)
        );
    }

    private List<PregeneratedOfferDto> generatePregeneratedOffers(GamePlaySession run, ObjectNode state) {
        ChapterSpec chapter = catalogService.findChapter(run.getTargetId()).orElse(null);
        if (chapter == null) {
            return List.of();
        }
        RunBuildDto baseBuild = readNodeAs(state.get("climbingBuild"), RunBuildDto.class);
        long runSeed = run.getSeed() != null ? run.getSeed() : 1L;
        List<PregeneratedOfferDto> offers = new ArrayList<>();
        for (int i = 0; i < chapter.seals().size(); i++) {
            SealSpec seal = chapter.seals().get(i);
            boolean prioritizeTechniques = seal.preferTechnique() || i < 2;
            long offerSeed = Integer.toUnsignedLong(
                    (int) (runSeed ^ seal.id().hashCode() ^ "climb_seal".hashCode()));
            List<UpgradeOptionDto> choices = catalogService.generateUpgradeChoices(
                    offerSeed, baseBuild, prioritizeTechniques);
            offers.add(new PregeneratedOfferDto("climb_seal", seal.id(), choices));
        }
        if (chapter.boss() != null && chapter.boss().lootThresholds() != null) {
            for (Double threshold : chapter.boss().lootThresholds()) {
                String sourceId = String.valueOf(threshold);
                long offerSeed = Integer.toUnsignedLong(
                        (int) (runSeed ^ sourceId.hashCode() ^ "boss_loot".hashCode()));
                List<UpgradeOptionDto> choices = catalogService.generateUpgradeChoices(
                        offerSeed, baseBuild, false);
                offers.add(new PregeneratedOfferDto("boss_loot", sourceId, choices));
            }
        }
        return offers;
    }

    private OfferResponse toOfferResponse(EmbeddedSkillOffer offer, int runRevision) {
        return new OfferResponse(
                offer.offerId(),
                offer.sourceType(),
                offer.sourceId(),
                offer.choices(),
                offer.status(),
                offer.selectedOptionId(),
                runRevision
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

    private <T> T readNodeAs(JsonNode node, Class<T> clazz) {
        if (node == null || node.isNull()) return null;
        try {
            return objectMapper.treeToValue(node, clazz);
        } catch (Exception e) {
            throw new IllegalStateException("JSON node deserialization failed", e);
        }
    }

    private List<String> readStringListNode(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        return objectMapper.convertValue(node, new TypeReference<>() {});
    }

    private List<Double> readDoubleListNode(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        return objectMapper.convertValue(node, new TypeReference<>() {});
    }

    private List<EmbeddedSkillOffer> readOffers(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Skill offers deserialization failed", e);
        }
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
