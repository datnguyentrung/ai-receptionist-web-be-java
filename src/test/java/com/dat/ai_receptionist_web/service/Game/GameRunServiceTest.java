package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GameRunServiceTest {
    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Mock private GameProfileEconomyService economyService;
    @Mock private GamePlayerRepository playerRepository;
    @Mock private GameWalletRepository gameWalletRepository;
    @Mock private GamePlayerStatsRepository playerStatsRepository;
    @Mock private GamePlaySessionRepository playSessionRepository;
    @Mock private GamePlayEventRepository playEventRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;

    private ObjectMapper objectMapper;
    private GameAdventureCatalogService catalogService;
    private GamePhysicalStatAdapter statAdapter;
    private GameRunService service;

    private GamePlayer player;
    private GameWallet gameWallet;
    private final Map<UUID, GamePlaySession> sessions = new HashMap<>();
    private final Set<String> claimKeys = new HashSet<>();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_ID);
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        catalogService = new GameAdventureCatalogService(objectMapper);
        statAdapter = new GamePhysicalStatAdapter(playerStatsRepository);
        service = new GameRunService(
                catalogService, statAdapter, economyService,
                playerRepository, gameWalletRepository,
                playSessionRepository, playEventRepository,
                objectMapper
        );

        player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setStudentId(STUDENT_ID);
        player.setAccountXp(0);
        player.setAccountLevel(1);
        player.setVersion(1);

        gameWallet = new GameWallet();
        gameWallet.setId(UUID.randomUUID());
        gameWallet.setStudentId(STUDENT_ID);
        gameWallet.setGoldG(500);

        sessions.clear();
        claimKeys.clear();

        lenient().when(playerRepository.findByStudentId(STUDENT_ID))
                .thenAnswer(inv -> Optional.of(player));
        lenient().when(playerRepository.save(any(GamePlayer.class)))
                .thenAnswer(inv -> {
                    player = inv.getArgument(0);
                    return player;
                });
        lenient().when(gameWalletRepository.findByStudentId(STUDENT_ID))
                .thenAnswer(inv -> Optional.of(gameWallet));
        lenient().when(economyService.getOrCreateWallet(STUDENT_ID)).thenReturn(gameWallet);
        GameProfileEconomyService rewards = new GameProfileEconomyService(null, playerRepository, gameWalletRepository, rewardLedgerRepository);
        lenient().when(economyService.applyRewardClaimsBatch(any(), any(), any(), any(), anyList(), anyBoolean()))
                .thenAnswer(inv -> rewards.applyRewardClaimsBatch(inv.getArgument(0), inv.getArgument(1),
                        inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), inv.getArgument(5)));
        lenient().when(playSessionRepository.save(any(GamePlaySession.class))).thenAnswer(inv -> {
            GamePlaySession s = inv.getArgument(0);
            sessions.put(s.getId(), s);
            return s;
        });
        lenient().when(playSessionRepository.findByIdAndStudentIdAndSessionTypeForUpdate(
                        any(), eq(STUDENT_ID), any()))
                .thenAnswer(inv -> {
                    GamePlaySession s = sessions.get(inv.getArgument(0));
                    String type = inv.getArgument(2);
                    return (s != null && type.equals(s.getSessionType())) ? Optional.of(s) : Optional.empty();
                });
        lenient().when(playSessionRepository.findByIdAndStudentIdAndSessionTypeAndParentSessionId(
                        any(), eq(STUDENT_ID), any(), any()))
                .thenAnswer(inv -> {
                    GamePlaySession s = sessions.get(inv.getArgument(0));
                    String type = inv.getArgument(2);
                    UUID parentId = inv.getArgument(3);
                    return (s != null && type.equals(s.getSessionType()) && parentId.equals(s.getParentSessionId()))
                            ? Optional.of(s) : Optional.empty();
                });
        lenient().when(playSessionRepository.findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        eq(STUDENT_ID), any(), any()))
                .thenAnswer(inv -> {
                    String type = inv.getArgument(1);
                    Collection<String> statuses = inv.getArgument(2);
                    return sessions.values().stream()
                            .filter(s -> type.equals(s.getSessionType()) && statuses.contains(s.getStatus()))
                            .max(Comparator.comparing(GamePlaySession::getStartedAt));
                });
        lenient().when(rewardLedgerRepository.insertIgnore(
                        any(), eq(STUDENT_ID), any(), any(), any(), anyInt(), any(), anyInt(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> claimKeys.add((String) inv.getArgument(3)) ? 1 : 0);
        lenient().when(economyService.applyLedgerMutation(eq(STUDENT_ID), eq("G"), anyInt(), any(), any()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(2);
                    gameWallet.setGoldG(gameWallet.getGoldG() + delta);
                    return gameWallet;
                });
        lenient().when(economyService.grantAccountXp(eq(STUDENT_ID), anyInt()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(1);
                    player.setAccountXp(player.getAccountXp() + delta);
                    player.setAccountLevel(GameAccountProgression.levelForTotalXp(player.getAccountXp()));
                    return player;
                });
        lenient().when(playerStatsRepository.findByStudentId(STUDENT_ID))
                .thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void progressInitialization_isIdempotentAndProvidesDefaultStats() {
        ProgressResponse first = service.getProgress(STUDENT_ID);
        assertEquals("adventure.1", first.catalogVersion());
        assertEquals(List.of("ch1_dojo"), first.unlockedChapterIds());
        assertEquals(List.of("cuon360"), first.ownedUltimateIds());
        assertEquals("cuon360", first.equippedUltimateId());
        assertEquals("tbot_classic", first.activeSkinId());
        assertEquals("default_baseline", first.physicalSnapshot().source());
        assertEquals(1.0, first.combatStats().damageMult());
        assertEquals(100, first.combatStats().maxHp());

        ProgressResponse second = service.getProgress(STUDENT_ID);
        assertEquals(first.revision(), second.revision());
    }

    @Test
    void physicalStatAdapter_mapsBoundedStatsFromPlayerStats() {
        GamePlayerStats statsEntity = new GamePlayerStats();
        statsEntity.setId(UUID.randomUUID());
        statsEntity.setStudentId(STUDENT_ID);
        statsEntity.setPStr(100.0);
        statsEntity.setPEnd(0.0);
        statsEntity.setPSpd(100.0);
        statsEntity.setPRef(100.0);
        statsEntity.setPAcc(100.0);
        when(playerStatsRepository.findByStudentId(STUDENT_ID))
                .thenReturn(Optional.of(statsEntity));

        PhysicalSnapshotDto snap = statAdapter.loadPhysicalSnapshot(STUDENT_ID);
        CombatStatsDto stats = statAdapter.mapToCombatStats(snap);

        assertEquals("stat_form", snap.source());
        assertEquals(1.3, stats.damageMult());
        assertEquals(95, stats.maxHp());
        assertEquals(1.15, stats.speedMult());
        assertEquals(0.92, stats.cadenceMult());
        assertEquals(0.85, stats.climbRecoverMult());
    }

    @Test
    void skillOfferDeterminism_sameSeedProducesIdenticalChoices() {
        RunBuildDto build = catalogService.createInitialBuild(100);
        List<UpgradeOptionDto> a = catalogService.generateUpgradeChoices(123456L, build, true);
        List<UpgradeOptionDto> b = catalogService.generateUpgradeChoices(123456L, build, true);
        assertEquals(3, a.size());
        assertEquals(a, b);
    }

    @Test
    void fullRunLifecycle_climbOfferBossVictoryUnlocksNextChapterAndCreditsRewardsOnce() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.1"));
        assertEquals("CLIMBING", run.status());
        assertEquals(1, run.revision());

        // Checkpoint awards platform coins idempotently
        CheckpointResponse cp1 = service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1", "ch1_p2"), 100.0, -240.0, 240.0, List.of()));
        assertEquals(10, cp1.coinsDelta());
        assertEquals(510, cp1.totalCoins());

        // Re-submitting same platforms awards 0 additional coins
        CheckpointResponse cp2 = service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(2, List.of("ch1_p1", "ch1_p2"), 100.0, -240.0, 240.0, List.of()));
        assertEquals(0, cp2.coinsDelta());
        assertEquals(510, cp2.totalCoins());

        // Request & select skill offer
        OfferResponse offer = service.requestOffer(STUDENT_ID, run.runId(),
                new RequestOfferRequest(3, "climb_seal", "ch1_seal_1"));
        assertEquals("PENDING", offer.status());
        assertEquals(3, offer.choices().size());

        String chosenId = offer.choices().get(0).id();
        RunResponse afterSelect = service.selectOffer(STUDENT_ID, run.runId(), offer.offerId(),
                new SelectOfferRequest(offer.runRevision(), chosenId));
        assertTrue(afterSelect.activeBuild().appliedOfferIds().contains(offer.offerId().toString()));

        // Enter boss gate
        RunResponse gateRun = service.enterBossGate(STUDENT_ID, run.runId(),
                new BossGateRequest(afterSelect.revision()));
        assertTrue(gateRun.gateUnlocked());
        assertEquals("BOSS_GATE", gateRun.status());

        // Start boss attempt
        BossAttemptResponse attempt = service.startBossAttempt(STUDENT_ID, run.runId(),
                new StartBossAttemptRequest(gateRun.revision(), "cuon360", null));
        assertEquals("IN_PROGRESS", attempt.status());

        // Finish boss attempt with valid victory
        BossFinishResponse finish = service.finishBossAttempt(STUDENT_ID, run.runId(), attempt.attemptId(),
                new FinishBossAttemptRequest(
                        attempt.runRevision(),
                        "victory",
                        32.5,
                        560.0,
                        List.of(new UltimateCastInput("cast-1", "cuon360", 156.0, 18.0)),
                        List.of(0.72, 0.36),
                        List.of(),
                        null, null, null, null
                ));

        assertTrue(finish.verified());
        assertEquals("victory", finish.outcome());
        assertEquals(60, finish.rewardCoins());
        assertEquals(120, finish.rewardExp());
        assertEquals(570, finish.newCoins());
        assertEquals("ch2_bamboo", finish.unlockedChapterId());
        assertTrue(finish.progress().unlockedChapterIds().contains("ch2_bamboo"));
        assertTrue(finish.progress().completedChapterIds().contains("ch1_dojo"));
    }

    @Test
    void skinShop_unlockDeductsCoinsAndInsufficientCoinsThrows() {
        service.getProgress(STUDENT_ID);
        ProgressResponse unlocked = service.unlockSkin(STUDENT_ID, "tbot_gold");
        assertTrue(unlocked.ownedSkinIds().contains("tbot_gold"));
        assertEquals("tbot_gold", unlocked.activeSkinId());
        assertEquals(380, unlocked.coins());

        // Drain coins and try to unlock shadow skin (180G)
        gameWallet.setGoldG(50);
        ApiException ex = assertThrows(ApiException.class, () -> service.unlockSkin(STUDENT_ID, "tbot_shadow"));
        assertEquals(GameErrorCode.INSUFFICIENT_COINS, ex.getErrorCode());
    }

    @Test
    void startedRunPhysicalSnapshotRemainsImmutableWhenStatFormGrows() {
        GamePlayerStats statForm = new GamePlayerStats();
        statForm.setId(UUID.randomUUID());
        statForm.setStudentId(STUDENT_ID);
        statForm.setPStr(50.0);
        statForm.setPEnd(50.0);
        statForm.setPSpd(50.0);
        statForm.setPRef(50.0);
        statForm.setPAcc(50.0);
        statForm.setPInt(50.0);
        when(playerStatsRepository.findByStudentId(STUDENT_ID))
                .thenReturn(Optional.of(statForm));

        service.getProgress(STUDENT_ID);
        RunResponse run1 = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.1"));
        assertEquals(50.0, run1.physicalSnapshot().strength(), 0.01);

        // Simulate verified mission reward increasing STR from 50 -> 90 while run1 is active
        statForm.setPStr(90.0);
        statForm.setVersion(2);

        RunResponse activeAfterGrowth = service.getActiveRun(STUDENT_ID).orElseThrow();
        assertEquals(run1.runId(), activeAfterGrowth.runId());
        assertEquals(50.0, activeAfterGrowth.physicalSnapshot().strength(), 0.01);

        // Starting a new run picks up the updated 90.0 STR
        RunResponse run2 = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.1"));
        assertNotEquals(run1.runId(), run2.runId());
        assertEquals(90.0, run2.physicalSnapshot().strength(), 0.01);
    }

    @Test
    void startRunPreGeneratesOffersAndFinishBossAttemptAutoCreatesAttemptAndReconstructsBuild() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.1"));
        assertNotNull(run.pregeneratedOffers());
        assertFalse(run.pregeneratedOffers().isEmpty());

        PregeneratedOfferDto firstSealOffer = run.pregeneratedOffers().stream()
                .filter(o -> "climb_seal".equals(o.sourceType()))
                .findFirst()
                .orElseThrow();
        String chosenOptionId = firstSealOffer.choices().get(0).id();

        UUID syntheticAttemptId = UUID.randomUUID();
        BossFinishResponse finish = service.finishBossAttempt(
                STUDENT_ID,
                run.runId(),
                syntheticAttemptId,
                new FinishBossAttemptRequest(
                        run.revision(),
                        "victory",
                        35.0,
                        1800.0,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new OfferSelectionInput("climb_seal", firstSealOffer.sourceId(), chosenOptionId)),
                        List.of(firstSealOffer.sourceId()),
                        Map.of("boss_cleared", true),
                        null
                )
        );

        assertTrue(finish.verified());
        assertEquals("victory", finish.outcome());
        assertEquals(Boolean.TRUE, finish.progress().tutorialFlags().get("boss_cleared"));
    }

    @Test
    void equipLoadout_validatesUnlockedSlotsOwnershipDuplicatesAndEmpty() {
        service.getProgress(STUDENT_ID);

        // Slot 1 only unlocked initially -> equipping 2 items throws VERIFICATION_REJECTED
        ApiException overLimit = assertThrows(ApiException.class,
                () -> service.equipLoadout(STUDENT_ID, new EquipLoadoutRequest(List.of("tolo", "side"))));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, overLimit.getErrorCode());

        // Empty loadout throws VERIFICATION_REJECTED
        ApiException empty = assertThrows(ApiException.class,
                () -> service.equipLoadout(STUDENT_ID, new EquipLoadoutRequest(List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, empty.getErrorCode());

        // Unlock slot 2 & slot 3 and set owned techniques via equippedLoadout
        player.setUnlockedLoadoutSlots(3);
        player.setEquippedLoadout("[\"tolo\",\"side\",\"spin\"]");

        ApiException duplicate = assertThrows(ApiException.class,
                () -> service.equipLoadout(STUDENT_ID, new EquipLoadoutRequest(List.of("tolo", "tolo"))));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, duplicate.getErrorCode());

        ApiException unowned = assertThrows(ApiException.class,
                () -> service.equipLoadout(STUDENT_ID, new EquipLoadoutRequest(List.of("tolo", "axe_kick"))));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, unowned.getErrorCode());

        ProgressResponse updated = service.equipLoadout(STUDENT_ID, new EquipLoadoutRequest(List.of("tolo", "side", "spin")));
        assertEquals(List.of("tolo", "side", "spin"), updated.equippedLoadout());
    }
}
