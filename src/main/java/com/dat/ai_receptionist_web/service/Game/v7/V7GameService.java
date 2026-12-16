package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.GameProfile;
import com.dat.ai_receptionist_web.domain.Game.GameWallet;
import com.dat.ai_receptionist_web.domain.Game.v7.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7GameDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameProfileRepository;
import com.dat.ai_receptionist_web.repository.Game.GameWalletRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.*;
import com.dat.ai_receptionist_web.service.Game.GameProfileEconomyService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class V7GameService {
    private static final List<String> ACTIVE_RUN_STATUSES = List.of("CLIMBING", "BOSS_GATE", "BOSS_ARENA");
    private static final double MIN_PLAUSIBLE_BOSS_CLEAR_SEC = 4.0;
    private static final double MAX_PLAUSIBLE_BOSS_CLEAR_SEC = 3600.0;
    private static final int MAX_EVENTS_PER_BATCH = 200;
    private static final double MIN_ULTIMATE_CAST_INTERVAL_SEC = 1.0;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final V7CatalogService catalogService;
    private final V7PhysicalStatAdapter statAdapter;
    private final GameProfileEconomyService economyService;
    private final GameProfileRepository gameProfileRepository;
    private final GameWalletRepository gameWalletRepository;
    private final GameV7ProfileRepository v7ProfileRepository;
    private final GameV7RunRepository v7RunRepository;
    private final GameV7SkillOfferRepository v7SkillOfferRepository;
    private final GameV7BossAttemptRepository v7BossAttemptRepository;
    private final GameV7RunEventRepository v7RunEventRepository;
    private final GameV7RewardClaimRepository v7RewardClaimRepository;
    private final ObjectMapper objectMapper;

    public CatalogResponse getCatalog() {
        return catalogService.getCatalogResponse();
    }

    @Transactional
    public ProgressResponse getProgress(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);
        return buildProgressResponse(tenantId, studentId, v7Profile);
    }

    @Transactional(readOnly = true)
    public Optional<RunResponse> getActiveRun(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        return v7RunRepository
                .findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(tenantId, studentId, ACTIVE_RUN_STATUSES)
                .map(this::toRunResponse);
    }

    @Transactional
    public RunResponse startRun(UUID studentId, StartRunRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        if (request == null || request.catalogVersion() == null
                || !catalogService.getCatalogVersion().equals(request.catalogVersion())) {
            throw new ApiException(GameErrorCode.CATALOG_VERSION_MISMATCH,
                    "Expected catalogVersion=" + catalogService.getCatalogVersion());
        }

        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);

        String chapterId = request.chapterId() != null ? request.chapterId() : V7CatalogService.DEFAULT_CHAPTER_ID;
        ChapterSpec chapter = catalogService.findChapter(chapterId)
                .orElseThrow(() -> new ApiException(GameErrorCode.CHAPTER_LOCKED, "Unknown chapter: " + chapterId));

        List<String> unlocked = readStringList(v7Profile.getUnlockedChapterIdsJson());
        if (!unlocked.contains(chapter.id())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Chapter not unlocked: " + chapter.id());
        }

        // Abandon any previously active run for this player
        v7RunRepository
                .findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(tenantId, studentId, ACTIVE_RUN_STATUSES)
                .ifPresent(existing -> {
                    existing.setStatus("ABANDONED");
                    existing.setEndedAt(Instant.now());
                    existing.setUpdatedAt(Instant.now());
                    existing.setRevision(existing.getRevision() + 1);
                    v7RunRepository.save(existing);
                });

        PhysicalSnapshotDto snapshot = statAdapter.loadPhysicalSnapshot(tenantId, studentId);
        CombatStatsDto combatStats = statAdapter.mapToCombatStats(snapshot);
        RunBuildDto initialBuild = catalogService.createInitialBuild(combatStats.maxHp());

        long seed = Integer.toUnsignedLong(SECURE_RANDOM.nextInt());
        if (seed == 0L) seed = 1L;

        GameV7Run run = new GameV7Run();
        run.setId(UUID.randomUUID());
        run.setTenantId(tenantId);
        run.setStudentId(studentId);
        run.setChapterId(chapter.id());
        run.setCatalogVersion(catalogService.getCatalogVersion());
        run.setStatus("CLIMBING");
        run.setScene("CLIMBING");
        run.setSeed(seed);
        run.setGateUnlocked(false);
        run.setLastSafeX(180.0);
        run.setLastSafeY(chapter.groundY());
        run.setBestHeight(0.0);
        run.setVisitedPlatformIdsJson("[]");
        run.setCollectedSealIdsJson("[]");
        run.setBossLootClaimedThresholdsJson("[]");
        run.setPhysicalSnapshotJson(writeJson(snapshot));
        run.setCombatStatsJson(writeJson(combatStats));
        run.setClimbingBuildJson(writeJson(initialBuild));
        run.setActiveBuildJson(writeJson(initialBuild));
        run.setRevision(1);
        run.setStartedAt(Instant.now());
        run.setUpdatedAt(Instant.now());

        v7RunRepository.save(run);
        return toRunResponse(run);
    }

    @Transactional
    public CheckpointResponse recordCheckpoint(UUID studentId, UUID runId, CheckpointRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!"CLIMBING".equals(run.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Checkpoint only allowed in CLIMBING state, current=" + run.getStatus());
        }
        validateEventsBatchSize(request.events());

        ChapterSpec chapter = catalogService.findChapter(run.getChapterId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));

        Map<String, PlatformSpec> platformMap = new HashMap<>();
        for (PlatformSpec p : chapter.platforms()) {
            platformMap.put(p.id(), p);
        }

        List<String> visited = new ArrayList<>(readStringList(run.getVisitedPlatformIdsJson()));
        int coinsDelta = 0;

        if (request.platformIds() != null) {
            for (String pid : request.platformIds()) {
                PlatformSpec spec = platformMap.get(pid);
                if (spec == null) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid platformId: " + pid);
                }
                if (!visited.contains(pid)) {
                    visited.add(pid);
                }
                if (spec.coinReward() > 0) {
                    String claimKey = "platform:" + run.getId() + ":" + pid;
                    boolean awarded = claimRewardIdempotently(
                            tenantId, studentId, run.getId(), claimKey, "PLATFORM_COIN", spec.coinReward(), 0);
                    if (awarded) {
                        coinsDelta += spec.coinReward();
                    }
                }
            }
        }

        if (request.lastSafeX() != null) run.setLastSafeX(request.lastSafeX());
        if (request.lastSafeY() != null) run.setLastSafeY(request.lastSafeY());
        if (request.bestHeight() != null) {
            run.setBestHeight(Math.max(run.getBestHeight(), request.bestHeight()));
        }
        run.setVisitedPlatformIdsJson(writeJson(visited));
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        recordEvents(tenantId, studentId, run.getId(), request.events());

        GameWallet wallet = gameWalletRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        return new CheckpointResponse(toRunResponse(run), coinsDelta, wallet.getGoldG());
    }

    @Transactional
    public OfferResponse requestOffer(UUID studentId, UUID runId, RequestOfferRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        String sourceType = request.sourceType();
        String sourceId = request.sourceId();
        if (sourceType == null || sourceId == null || sourceId.isBlank()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Missing sourceType or sourceId");
        }

        // Idempotent: if offer already exists for (runId, sourceType, sourceId), return it
        Optional<GameV7SkillOffer> existing = v7SkillOfferRepository
                .findByRunIdAndSourceTypeAndSourceId(run.getId(), sourceType, sourceId);
        if (existing.isPresent()) {
            return toOfferResponse(existing.get(), run.getRevision());
        }

        ChapterSpec chapter = catalogService.findChapter(run.getChapterId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));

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
            List<String> collectedSeals = new ArrayList<>(readStringList(run.getCollectedSealIdsJson()));
            if (!collectedSeals.contains(sourceId)) {
                collectedSeals.add(sourceId);
                run.setCollectedSealIdsJson(writeJson(collectedSeals));
            }
        } else if ("boss_loot".equals(sourceType)) {
            if (!"BOSS_ARENA".equals(run.getStatus())) {
                throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION, "boss_loot requires BOSS_ARENA state");
            }
            prioritizeTechniques = false;
        } else {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid sourceType: " + sourceType);
        }

        RunBuildDto activeBuild = readJson(run.getActiveBuildJson(), RunBuildDto.class);
        long offerSeed = Integer.toUnsignedLong((int) (run.getSeed() ^ sourceId.hashCode() ^ sourceType.hashCode()));
        List<UpgradeOptionDto> choices = catalogService.generateUpgradeChoices(offerSeed, activeBuild, prioritizeTechniques);

        GameV7SkillOffer offer = new GameV7SkillOffer();
        offer.setId(UUID.randomUUID());
        offer.setTenantId(tenantId);
        offer.setRunId(run.getId());
        offer.setStudentId(studentId);
        offer.setSourceType(sourceType);
        offer.setSourceId(sourceId);
        offer.setSeed(offerSeed);
        offer.setChoicesJson(writeJson(choices));
        offer.setStatus("PENDING");
        offer.setCreatedAt(Instant.now());
        v7SkillOfferRepository.save(offer);

        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        return toOfferResponse(offer, run.getRevision());
    }

    @Transactional
    public RunResponse selectOffer(UUID studentId, UUID runId, UUID offerId, SelectOfferRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        GameV7SkillOffer offer = v7SkillOfferRepository
                .findByIdAndTenantIdAndStudentIdAndRunId(offerId, tenantId, studentId, runId)
                .orElseThrow(() -> new ApiException(GameErrorCode.INVALID_SKILL_CHOICE, "Offer not found"));

        if (!"PENDING".equals(offer.getStatus())) {
            throw new ApiException(GameErrorCode.OFFER_ALREADY_SELECTED);
        }

        List<UpgradeOptionDto> choices = readJsonList(offer.getChoicesJson(), new TypeReference<>() {});
        boolean validChoice = request.optionId() != null
                && choices.stream().anyMatch(c -> c.id().equals(request.optionId()));
        if (!validChoice) {
            throw new ApiException(GameErrorCode.INVALID_SKILL_CHOICE, "Option not in offer choices: " + request.optionId());
        }

        RunBuildDto currentBuild = readJson(run.getActiveBuildJson(), RunBuildDto.class);
        RunBuildDto nextBuild = catalogService.applyUpgradeChoice(currentBuild, offer.getId().toString(), choices, request.optionId());

        offer.setStatus("SELECTED");
        offer.setSelectedOptionId(request.optionId());
        offer.setResolvedAt(Instant.now());
        v7SkillOfferRepository.save(offer);

        run.setActiveBuildJson(writeJson(nextBuild));
        if ("CLIMBING".equals(run.getStatus())) {
            run.setClimbingBuildJson(writeJson(nextBuild));
        }
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        return toRunResponse(run);
    }

    @Transactional
    public RunResponse enterBossGate(UUID studentId, UUID runId, BossGateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!"CLIMBING".equals(run.getStatus()) && !"BOSS_GATE".equals(run.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Cannot enter boss gate from state=" + run.getStatus());
        }

        run.setClimbingBuildJson(run.getActiveBuildJson());
        run.setGateUnlocked(true);
        run.setStatus("BOSS_GATE");
        run.setScene("BOSS_GATE");
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        return toRunResponse(run);
    }

    @Transactional
    public BossAttemptResponse startBossAttempt(UUID studentId, UUID runId, StartBossAttemptRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        if (!run.isGateUnlocked() || (!"BOSS_GATE".equals(run.getStatus()) && !"BOSS_ARENA".equals(run.getStatus()))) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Boss gate must be unlocked before starting a boss attempt");
        }

        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);
        String ultimateId = request.equippedUltimateId() != null && !request.equippedUltimateId().isBlank()
                ? request.equippedUltimateId()
                : v7Profile.getEquippedUltimateId();

        List<String> ownedUltimates = readStringList(v7Profile.getOwnedUltimateIdsJson());
        if (!ownedUltimates.contains(ultimateId)) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Ultimate not owned: " + ultimateId);
        }

        // Reset active build to climbing build snapshot and clear boss loot thresholds
        run.setActiveBuildJson(run.getClimbingBuildJson());
        run.setBossLootClaimedThresholdsJson("[]");

        GameV7BossAttempt attempt = new GameV7BossAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(tenantId);
        attempt.setRunId(run.getId());
        attempt.setStudentId(studentId);
        attempt.setChapterId(run.getChapterId());
        attempt.setEquippedUltimateId(ultimateId);
        attempt.setStatus("IN_PROGRESS");
        attempt.setVerificationStatus("PENDING");
        attempt.setStartedAt(Instant.now());
        v7BossAttemptRepository.save(attempt);

        run.setActiveBossAttemptId(attempt.getId());
        run.setStatus("BOSS_ARENA");
        run.setScene("BOSS_ARENA");
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        return new BossAttemptResponse(
                attempt.getId(),
                run.getId(),
                attempt.getChapterId(),
                attempt.getEquippedUltimateId(),
                attempt.getStatus(),
                run.getRevision(),
                attempt.getStartedAt()
        );
    }

    @Transactional
    public BossFinishResponse finishBossAttempt(
            UUID studentId,
            UUID runId,
            UUID attemptId,
            FinishBossAttemptRequest request
    ) {
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        requireExpectedRevision(run, request != null ? request.expectedRevision() : null);

        GameV7BossAttempt attempt = v7BossAttemptRepository
                .findByIdAndTenantIdAndStudentIdAndRunId(attemptId, tenantId, studentId, runId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND));

        if (!"IN_PROGRESS".equals(attempt.getStatus())) {
            throw new ApiException(GameErrorCode.INVALID_STATE_TRANSITION,
                    "Boss attempt already finished: " + attempt.getStatus());
        }

        String outcome = request.outcome() != null ? request.outcome().toLowerCase() : "";
        if (!"victory".equals(outcome) && !"defeat".equals(outcome)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid outcome: " + outcome);
        }

        ChapterSpec chapter = catalogService.findChapter(run.getChapterId())
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);
        CombatStatsDto combatStats = readJson(run.getCombatStatsJson(), CombatStatsDto.class);
        RunBuildDto activeBuild = readJson(run.getActiveBuildJson(), RunBuildDto.class);

        recordEvents(tenantId, studentId, run.getId(), request.events());

        attempt.setOutcome(outcome);
        attempt.setClockSec(request.clockSec());
        attempt.setDamageDone(request.damageDone());
        attempt.setUltimateCastsJson(writeJson(request.ultimateCasts() != null ? request.ultimateCasts() : List.of()));
        attempt.setBossLootThresholdsJson(writeJson(request.bossLootClaimedThresholds() != null ? request.bossLootClaimedThresholds() : List.of()));
        attempt.setFinishedAt(Instant.now());

        if ("defeat".equals(outcome)) {
            attempt.setStatus("DEFEAT");
            attempt.setVerificationStatus("VERIFIED");
            attempt.setVerificationReason("DEFEAT_RECORDED");
            v7BossAttemptRepository.save(attempt);

            // Reset active build back to climbing build for retry
            run.setActiveBuildJson(run.getClimbingBuildJson());
            run.setBossLootClaimedThresholdsJson("[]");
            run.setActiveBossAttemptId(null);
            run.setStatus("BOSS_GATE");
            run.setScene("BOSS_GATE");
            run.setRevision(run.getRevision() + 1);
            run.setUpdatedAt(Instant.now());
            v7RunRepository.save(run);

            ProgressResponse progress = buildProgressResponse(tenantId, studentId, v7Profile);
            return new BossFinishResponse(
                    true, "DEFEAT_RECORDED", "defeat",
                    0, 0,
                    progress.coins(), progress.exp(), progress.level(), false,
                    null, progress
            );
        }

        // Layer 2: Victory Anti-Cheat Verification
        String rejectionReason = verifyVictorySubmission(chapter, v7Profile, combatStats, activeBuild, attempt, request);
        if (rejectionReason != null) {
            attempt.setStatus("REJECTED");
            attempt.setVerificationStatus("REJECTED");
            attempt.setVerificationReason(rejectionReason);
            attempt.setRewardCoins(0);
            attempt.setRewardExp(0);
            v7BossAttemptRepository.save(attempt);
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, rejectionReason);
        }

        // Layer 3: Server-authoritative reward computation + idempotent ledger commit
        int rewardCoins = chapter.victoryCoins();
        int rewardExp = chapter.victoryExp();
        String claimKey = "victory:" + run.getId() + ":" + attempt.getId();

        GameProfile profileBefore = gameProfileRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        int levelBefore = profileBefore.getAccountLevel();

        boolean awarded = claimRewardIdempotently(
                tenantId, studentId, run.getId(), claimKey, "BOSS_VICTORY", rewardCoins, rewardExp);

        attempt.setStatus("VICTORY");
        attempt.setVerificationStatus("VERIFIED");
        attempt.setVerificationReason("OK");
        attempt.setRewardCoins(awarded ? rewardCoins : 0);
        attempt.setRewardExp(awarded ? rewardExp : 0);
        v7BossAttemptRepository.save(attempt);

        // Update chapter completion & unlock next chapter
        List<String> completed = new ArrayList<>(readStringList(v7Profile.getCompletedChapterIdsJson()));
        if (!completed.contains(chapter.id())) {
            completed.add(chapter.id());
            v7Profile.setCompletedChapterIdsJson(writeJson(completed));
        }

        String nextChapterId = catalogService.getNextChapterId(chapter.id());
        String newlyUnlockedChapterId = null;
        if (nextChapterId != null) {
            List<String> unlocked = new ArrayList<>(readStringList(v7Profile.getUnlockedChapterIdsJson()));
            if (!unlocked.contains(nextChapterId)) {
                unlocked.add(nextChapterId);
                v7Profile.setUnlockedChapterIdsJson(writeJson(unlocked));
                newlyUnlockedChapterId = nextChapterId;
            }
        }
        v7Profile.setRevision(v7Profile.getRevision() + 1);
        v7Profile.setUpdatedAt(Instant.now());
        v7ProfileRepository.save(v7Profile);

        // Close run
        run.setStatus("COMPLETED");
        run.setScene("VICTORY");
        run.setActiveBossAttemptId(null);
        run.setEndedAt(Instant.now());
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);

        ProgressResponse progress = buildProgressResponse(tenantId, studentId, v7Profile);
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
        UUID tenantId = TenantContext.requireTenantId();
        GameV7Run run = requireOwnedRun(tenantId, studentId, runId);
        if (!ACTIVE_RUN_STATUSES.contains(run.getStatus())) {
            return new AbandonResponse(true);
        }
        run.setStatus("ABANDONED");
        run.setEndedAt(Instant.now());
        run.setRevision(run.getRevision() + 1);
        run.setUpdatedAt(Instant.now());
        v7RunRepository.save(run);
        return new AbandonResponse(true);
    }

    @Transactional
    public ProgressResponse equipUltimate(UUID studentId, EquipUltimateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);

        String ultimateId = request != null ? request.ultimateId() : null;
        if (ultimateId == null || catalogService.findUltimate(ultimateId).isEmpty()) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Unknown ultimate: " + ultimateId);
        }
        List<String> owned = readStringList(v7Profile.getOwnedUltimateIdsJson());
        if (!owned.contains(ultimateId)) {
            throw new ApiException(GameErrorCode.ULTIMATE_NOT_OWNED, "Ultimate not owned: " + ultimateId);
        }

        v7Profile.setEquippedUltimateId(ultimateId);
        v7Profile.setRevision(v7Profile.getRevision() + 1);
        v7Profile.setUpdatedAt(Instant.now());
        v7ProfileRepository.save(v7Profile);
        return buildProgressResponse(tenantId, studentId, v7Profile);
    }

    @Transactional
    public ProgressResponse equipSkin(UUID studentId, EquipSkinRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);

        String skinId = request != null ? request.skinId() : null;
        if (skinId == null || catalogService.findSkin(skinId).isEmpty()) {
            throw new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Unknown skin: " + skinId);
        }
        List<String> owned = readStringList(v7Profile.getOwnedSkinIdsJson());
        if (!owned.contains(skinId)) {
            throw new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Skin not owned: " + skinId);
        }

        v7Profile.setActiveSkinId(skinId);
        v7Profile.setRevision(v7Profile.getRevision() + 1);
        v7Profile.setUpdatedAt(Instant.now());
        v7ProfileRepository.save(v7Profile);
        return buildProgressResponse(tenantId, studentId, v7Profile);
    }

    @Transactional
    public ProgressResponse unlockSkin(UUID studentId, String skinId) {
        UUID tenantId = TenantContext.requireTenantId();
        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);

        SkinSpec skin = catalogService.findSkin(skinId)
                .orElseThrow(() -> new ApiException(GameErrorCode.SKIN_NOT_OWNED, "Unknown skin: " + skinId));

        List<String> owned = new ArrayList<>(readStringList(v7Profile.getOwnedSkinIdsJson()));
        if (owned.contains(skin.id())) {
            return buildProgressResponse(tenantId, studentId, v7Profile);
        }

        if (skin.costG() > 0) {
            GameWallet wallet = gameWalletRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
            if (wallet.getGoldG() < skin.costG()) {
                throw new ApiException(GameErrorCode.INSUFFICIENT_COINS,
                        "Need " + skin.costG() + " coins, have " + wallet.getGoldG());
            }
            economyService.applyLedgerMutation(
                    studentId, "G", -skin.costG(), "V7_SKIN_UNLOCK", "skin:" + skin.id());
        }

        owned.add(skin.id());
        v7Profile.setOwnedSkinIdsJson(writeJson(owned));
        v7Profile.setActiveSkinId(skin.id());
        v7Profile.setRevision(v7Profile.getRevision() + 1);
        v7Profile.setUpdatedAt(Instant.now());
        v7ProfileRepository.save(v7Profile);
        return buildProgressResponse(tenantId, studentId, v7Profile);
    }

    @Transactional
    public ProgressResponse updateTutorialFlags(UUID studentId, TutorialFlagsRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        economyService.bootstrapOrGetProfile(studentId, null);
        GameV7Profile v7Profile = getOrCreateV7Profile(tenantId, studentId);

        Map<String, Boolean> current = new LinkedHashMap<>(readBoolMap(v7Profile.getTutorialFlagsJson()));
        if (request != null && request.flags() != null) {
            current.putAll(request.flags());
        }
        v7Profile.setTutorialFlagsJson(writeJson(current));
        v7Profile.setRevision(v7Profile.getRevision() + 1);
        v7Profile.setUpdatedAt(Instant.now());
        v7ProfileRepository.save(v7Profile);
        return buildProgressResponse(tenantId, studentId, v7Profile);
    }

    // ---- Verification Helpers ----

    private String verifyVictorySubmission(
            ChapterSpec chapter,
            GameV7Profile v7Profile,
            CombatStatsDto combatStats,
            RunBuildDto activeBuild,
            GameV7BossAttempt attempt,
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

        // Validate ultimate casts
        List<String> ownedUltimates = readStringList(v7Profile.getOwnedUltimateIdsJson());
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
            if (ultId == null || !ownedUltimates.contains(ultId) || !ultId.equals(attempt.getEquippedUltimateId())) {
                return "UNOWNED_OR_MISMATCHED_ULTIMATE";
            }
            int expectedSingleUlt = catalogService.computeUltimateDamage(
                    ultId, activeBuild.powerMult(), combatStats.damageMult());
            if (cast.damage() != null && cast.damage() > expectedSingleUlt * 1.25) {
                return "IMPLAUSIBLE_ULTIMATE_DAMAGE";
            }
            maxUltDamageTotal += expectedSingleUlt * 1.25;
        }

        // Max plausible DPS from normal techniques + ultimates (generous safety margin for crits/overkill)
        double maxBaseDps = 65.0; // generous upper bound across all 6 techniques
        double effectiveDps = maxBaseDps * combatStats.damageMult() * activeBuild.powerMult()
                / Math.max(0.4, activeBuild.rateMult() * combatStats.cadenceMult());
        double maxPlausibleDamage = (effectiveDps * req.clockSec()) + maxUltDamageTotal + 250.0;

        if (req.damageDone() > maxPlausibleDamage) {
            return "IMPLAUSIBLE_DAMAGE_OUTPUT";
        }

        // Validate loot thresholds claimed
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

    private boolean claimRewardIdempotently(
            UUID tenantId,
            UUID studentId,
            UUID runId,
            String claimKey,
            String rewardType,
            int coins,
            int exp
    ) {
        int inserted = v7RewardClaimRepository.insertIgnore(
                UUID.randomUUID(),
                tenantId,
                studentId,
                runId,
                claimKey,
                rewardType,
                coins,
                exp,
                Instant.now()
        );
        if (inserted == 0) {
            return false;
        }

        if (coins > 0) {
            economyService.applyLedgerMutation(studentId, "G", coins, "V7_" + rewardType, claimKey);
        }
        if (exp > 0) {
            economyService.grantAccountXp(studentId, exp);
        }
        return true;
    }

    private void validateEventsBatchSize(List<RunEventInput> events) {
        if (events != null && events.size() > MAX_EVENTS_PER_BATCH) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                    "Event batch exceeds max size: " + MAX_EVENTS_PER_BATCH);
        }
    }

    private void recordEvents(UUID tenantId, UUID studentId, UUID runId, List<RunEventInput> events) {
        if (events == null || events.isEmpty()) return;
        validateEventsBatchSize(events);
        int lastSeq = v7RunEventRepository.findTopByRunIdOrderBySeqDesc(runId)
                .map(GameV7RunEvent::getSeq)
                .orElse(0);
        for (RunEventInput ev : events) {
            if (ev == null || ev.seq() == null || ev.eventType() == null) continue;
            if (ev.seq() <= lastSeq || v7RunEventRepository.existsByRunIdAndSeq(runId, ev.seq())) {
                continue;
            }
            GameV7RunEvent entity = new GameV7RunEvent();
            entity.setId(UUID.randomUUID());
            entity.setTenantId(tenantId);
            entity.setStudentId(studentId);
            entity.setRunId(runId);
            entity.setSeq(ev.seq());
            entity.setEventType(ev.eventType());
            entity.setPayloadJson(writeJson(ev.payload() != null ? ev.payload() : Map.of()));
            entity.setCreatedAt(Instant.now());
            v7RunEventRepository.save(entity);
            lastSeq = ev.seq();
        }
    }

    // ---- Internal Helpers ----

    private GameV7Profile getOrCreateV7Profile(UUID tenantId, UUID studentId) {
        return v7ProfileRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameV7Profile p = new GameV7Profile();
            p.setId(UUID.randomUUID());
            p.setTenantId(tenantId);
            p.setStudentId(studentId);
            p.setCatalogVersion(catalogService.getCatalogVersion());
            p.setUnlockedChapterIdsJson("[\"ch1_dojo\"]");
            p.setCompletedChapterIdsJson("[]");
            p.setOwnedUltimateIdsJson("[\"cuon360\"]");
            p.setEquippedUltimateId(V7CatalogService.DEFAULT_ULTIMATE_ID);
            p.setOwnedSkinIdsJson("[\"tbot_classic\"]");
            p.setActiveSkinId(V7CatalogService.DEFAULT_SKIN_ID);
            p.setTutorialFlagsJson("{}");
            p.setRevision(1);
            p.setCreatedAt(Instant.now());
            p.setUpdatedAt(Instant.now());
            return v7ProfileRepository.save(p);
        });
    }

    private GameV7Run requireOwnedRun(UUID tenantId, UUID studentId, UUID runId) {
        return v7RunRepository.findByIdAndTenantIdAndStudentId(runId, tenantId, studentId)
                .orElseThrow(() -> new ApiException(GameErrorCode.RUN_NOT_FOUND));
    }

    private void requireExpectedRevision(GameV7Run run, Integer expectedRevision) {
        if (expectedRevision != null && expectedRevision != run.getRevision()) {
            throw new ApiException(GameErrorCode.REVISION_CONFLICT,
                    "Expected revision=" + expectedRevision + ", actual=" + run.getRevision());
        }
    }

    private ProgressResponse buildProgressResponse(UUID tenantId, UUID studentId, GameV7Profile v7Profile) {
        GameProfile gameProfile = gameProfileRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        GameWallet wallet = gameWalletRepository.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        PhysicalSnapshotDto snapshot = statAdapter.loadPhysicalSnapshot(tenantId, studentId);
        CombatStatsDto combatStats = statAdapter.mapToCombatStats(snapshot);
        RunResponse activeRun = v7RunRepository
                .findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(tenantId, studentId, ACTIVE_RUN_STATUSES)
                .map(this::toRunResponse)
                .orElse(null);

        return new ProgressResponse(
                studentId,
                tenantId,
                catalogService.getCatalogVersion(),
                wallet.getGoldG(),
                gameProfile.getAccountXp(),
                gameProfile.getAccountLevel(),
                readStringList(v7Profile.getUnlockedChapterIdsJson()),
                readStringList(v7Profile.getCompletedChapterIdsJson()),
                readStringList(v7Profile.getOwnedUltimateIdsJson()),
                v7Profile.getEquippedUltimateId(),
                readStringList(v7Profile.getOwnedSkinIdsJson()),
                v7Profile.getActiveSkinId(),
                readBoolMap(v7Profile.getTutorialFlagsJson()),
                snapshot,
                combatStats,
                activeRun,
                v7Profile.getRevision()
        );
    }

    private RunResponse toRunResponse(GameV7Run run) {
        return new RunResponse(
                run.getId(),
                run.getChapterId(),
                run.getCatalogVersion(),
                run.getStatus(),
                run.getScene(),
                run.getSeed(),
                run.isGateUnlocked(),
                run.getLastSafeX(),
                run.getLastSafeY(),
                run.getBestHeight(),
                readStringList(run.getVisitedPlatformIdsJson()),
                readStringList(run.getCollectedSealIdsJson()),
                readDoubleList(run.getBossLootClaimedThresholdsJson()),
                readJson(run.getPhysicalSnapshotJson(), PhysicalSnapshotDto.class),
                readJson(run.getCombatStatsJson(), CombatStatsDto.class),
                readJson(run.getClimbingBuildJson(), RunBuildDto.class),
                readJson(run.getActiveBuildJson(), RunBuildDto.class),
                run.getActiveBossAttemptId(),
                run.getRevision(),
                run.getStartedAt()
        );
    }

    private OfferResponse toOfferResponse(GameV7SkillOffer offer, int runRevision) {
        List<UpgradeOptionDto> choices = readJsonList(offer.getChoicesJson(), new TypeReference<>() {});
        return new OfferResponse(
                offer.getId(),
                offer.getSourceType(),
                offer.getSourceId(),
                choices,
                offer.getStatus(),
                offer.getSelectedOptionId(),
                runRevision
        );
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }

    private <T> T readJson(String json, Class<T> clazz) {
        try {
            return objectMapper.readValue(json, clazz);
        } catch (Exception e) {
            throw new IllegalStateException("JSON deserialization failed", e);
        }
    }

    private <T> List<T> readJsonList(String json, TypeReference<List<T>> typeRef) {
        try {
            return objectMapper.readValue(json, typeRef);
        } catch (Exception e) {
            throw new IllegalStateException("JSON list deserialization failed", e);
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        return readJsonList(json, new TypeReference<>() {});
    }

    private List<Double> readDoubleList(String json) {
        if (json == null || json.isBlank()) return List.of();
        return readJsonList(json, new TypeReference<>() {});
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
