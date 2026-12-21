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
    @Mock private GamePlaySessionRepository playSessionRepository;
    @Mock private GamePlayEventRepository playEventRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;

    private ObjectMapper objectMapper;
    private GameAdventureCatalogService catalogService;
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
        service = new GameRunService(
                catalogService, economyService,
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
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void progressInitialization_isIdempotentAndHasNoCombatState() {
        ProgressResponse first = service.getProgress(STUDENT_ID);
        assertEquals("adventure.2", first.catalogVersion());
        assertEquals(List.of("ch1_dojo"), first.unlockedChapterIds());
        assertEquals("tbot_classic", first.activeSkinId());
        assertNull(first.activeRun());

        ProgressResponse second = service.getProgress(STUDENT_ID);
        assertEquals(first.revision(), second.revision());
    }

    @Test
    void catalogHasNoBossOrCardData_andEveryChapterEndsWithAGatePlatform() {
        CatalogResponse catalog = service.getCatalog();
        assertEquals(6, catalog.chapters().size());
        for (ChapterSpec ch : catalog.chapters()) {
            PlatformSpec last = ch.platforms().get(ch.platforms().size() - 1);
            assertEquals("checkpoint", last.kind());
            assertTrue(ch.victoryCoins() > 0);
        }
        assertEquals(3, catalog.skins().size());
    }

    @Test
    void checkpointAwardsPlatformCoinsOnceAndAcceptsRiskyRoutePlatforms() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.2"));
        assertEquals("CLIMBING", run.status());
        assertEquals(1, run.revision());

        // ch1_r1 is the optional risky-route platform (bonus coins)
        CheckpointResponse cp1 = service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1", "ch1_p2", "ch1_r1"), 100.0, -310.0, 310.0, List.of()));
        assertEquals(5 + 5 + 20, cp1.coinsDelta());
        assertEquals(530, cp1.totalCoins());

        CheckpointResponse cp2 = service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(2, List.of("ch1_p1", "ch1_r1"), 100.0, -310.0, 310.0, List.of()));
        assertEquals(0, cp2.coinsDelta());
        assertEquals(530, cp2.totalCoins());
    }

    @Test
    void checkpointRejectsUnknownPlatformIds() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.2"));
        ApiException ex = assertThrows(ApiException.class, () -> service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(1, List.of("ch9_nope"), 0.0, 0.0, 0.0, List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, ex.getErrorCode());
    }

    @Test
    void completeRun_unlocksNextChapterAndCreditsRewardsExactlyOnce() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.2"));
        ChapterSpec ch1 = catalogService.findChapter("ch1_dojo").orElseThrow();
        List<String> allPlatforms = ch1.platforms().stream().map(PlatformSpec::id).filter(id -> !id.equals("ch1_p0")).toList();
        CheckpointResponse cp = service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(1, allPlatforms, 180.0, -1240.0, 1240.0, List.of()));

        CompleteRunResponse done = service.completeRun(STUDENT_ID, run.runId(), new CompleteRunRequest(cp.run().revision()));
        assertTrue(done.completed());
        assertEquals(ch1.victoryCoins(), done.rewardCoins());
        assertEquals(ch1.victoryExp(), done.rewardExp());
        assertEquals("ch2_bamboo", done.unlockedChapterId());
        assertTrue(done.progress().unlockedChapterIds().contains("ch2_bamboo"));
        assertTrue(done.progress().completedChapterIds().contains("ch1_dojo"));
        assertNull(done.progress().activeRun());

        // The run is closed; completing again is an invalid transition and cannot double-pay
        int coinsAfter = gameWallet.getGoldG();
        ApiException again = assertThrows(ApiException.class,
                () -> service.completeRun(STUDENT_ID, run.runId(), null));
        assertEquals(GameErrorCode.INVALID_STATE_TRANSITION, again.getErrorCode());
        assertEquals(coinsAfter, gameWallet.getGoldG());
    }

    @Test
    void completeRun_isRejectedWhenTheSummitPlatformWasNeverReached() {
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.2"));
        service.recordCheckpoint(STUDENT_ID, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1"), 100.0, -115.0, 115.0, List.of()));
        ApiException ex = assertThrows(ApiException.class, () -> service.completeRun(STUDENT_ID, run.runId(), null));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, ex.getErrorCode());
        assertFalse(service.getProgress(STUDENT_ID).completedChapterIds().contains("ch1_dojo"));
    }

    @Test
    void startRun_closesLegacyBossRunsLeftOverFromBeforeTheRemoval() {
        GamePlaySession legacy = new GamePlaySession();
        legacy.setId(UUID.randomUUID());
        legacy.setStudentId(STUDENT_ID);
        legacy.setSessionType(GamePlaySession.TYPE_RUN);
        legacy.setTargetId("ch1_dojo");
        legacy.setStatus("BOSS_ARENA");
        legacy.setStateVersion(3);
        legacy.setStateJson("{}");
        legacy.setStartedAt(java.time.Instant.now().minusSeconds(60));
        legacy.setUpdatedAt(java.time.Instant.now());
        sessions.put(legacy.getId(), legacy);

        // A legacy boss run is not an active climbing run...
        assertTrue(service.getActiveRun(STUDENT_ID).isEmpty());

        service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "adventure.2"));
        assertEquals("ABANDONED", legacy.getStatus());
    }

    @Test
    void skinShop_unlockDeductsCoinsAndInsufficientCoinsThrows() {
        service.getProgress(STUDENT_ID);
        ProgressResponse unlocked = service.unlockSkin(STUDENT_ID, "tbot_gold");
        assertTrue(unlocked.ownedSkinIds().contains("tbot_gold"));
        assertEquals("tbot_gold", unlocked.activeSkinId());
        assertEquals(380, unlocked.coins());

        gameWallet.setGoldG(50);
        ApiException ex = assertThrows(ApiException.class, () -> service.unlockSkin(STUDENT_ID, "tbot_shadow"));
        assertEquals(GameErrorCode.INSUFFICIENT_COINS, ex.getErrorCode());
    }

    @Test
    void tutorialFlags_areMergedAndPersisted() {
        service.getProgress(STUDENT_ID);
        ProgressResponse updated = service.updateTutorialFlags(STUDENT_ID,
                new TutorialFlagsRequest(Map.of("climbDone", true)));
        assertEquals(Boolean.TRUE, updated.tutorialFlags().get("climbDone"));
    }
}
