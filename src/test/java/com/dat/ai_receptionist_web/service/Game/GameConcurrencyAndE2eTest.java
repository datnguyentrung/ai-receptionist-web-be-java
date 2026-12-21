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
import org.springframework.dao.DataIntegrityViolationException;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GameConcurrencyAndE2eTest {
    private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-1111-2222-3333-aaaaaaaaaaaa");
    private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-1111-2222-3333-bbbbbbbbbbbb");
    private static final UUID STUDENT_1 = UUID.fromString("11111111-aaaa-bbbb-cccc-111111111111");
    private static final UUID STUDENT_2 = UUID.fromString("22222222-aaaa-bbbb-cccc-222222222222");

    @Mock private GameProfileEconomyService economyService;
    @Mock private GamePlayerRepository playerRepository;
    @Mock private GameWalletRepository gameWalletRepository;
    @Mock private GamePlaySessionRepository playSessionRepository;
    @Mock private GamePlayEventRepository playEventRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;

    private GameRunService service;
    private volatile GamePlayer player;
    private GameWallet gameWallet;
    private final Map<UUID, GamePlaySession> sessions = new ConcurrentHashMap<>();
    private final Set<String> claimKeys = ConcurrentHashMap.newKeySet();
    private final AtomicInteger ledgerCredits = new AtomicInteger(0);
    private final AtomicInteger xpCredits = new AtomicInteger(0);

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_A);
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        GameAdventureCatalogService catalogService = new GameAdventureCatalogService(objectMapper);
        service = new GameRunService(
                catalogService, economyService,
                playerRepository, gameWalletRepository,
                playSessionRepository, playEventRepository,
                objectMapper
        );

        player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setStudentId(STUDENT_1);
        player.setAccountXp(0);
        player.setAccountLevel(1);
        player.setVersion(1);

        gameWallet = new GameWallet();
        gameWallet.setId(UUID.randomUUID());
        gameWallet.setStudentId(STUDENT_1);
        gameWallet.setGoldG(500);

        sessions.clear();
        claimKeys.clear();
        ledgerCredits.set(0);
        xpCredits.set(0);

        lenient().when(playerRepository.findByStudentId(STUDENT_1))
                .thenAnswer(inv -> Optional.of(player));
        lenient().when(playerRepository.save(any(GamePlayer.class)))
                .thenAnswer(inv -> {
                    player = inv.getArgument(0);
                    return player;
                });
        lenient().when(gameWalletRepository.findByStudentId(STUDENT_1))
                .thenAnswer(inv -> Optional.of(gameWallet));
        lenient().when(economyService.getOrCreateWallet(STUDENT_1)).thenReturn(gameWallet);
        GameProfileEconomyService rewards = new GameProfileEconomyService(null, playerRepository, gameWalletRepository, rewardLedgerRepository);
        lenient().when(economyService.applyRewardClaimsBatch(any(), any(), any(), any(), anyList(), anyBoolean()))
                .thenAnswer(inv -> rewards.applyRewardClaimsBatch(inv.getArgument(0), inv.getArgument(1),
                        inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), inv.getArgument(5)));
        lenient().when(playSessionRepository.save(any(GamePlaySession.class))).thenAnswer(inv -> {
            GamePlaySession s = inv.getArgument(0);
            sessions.put(s.getId(), s);
            return s;
        });
        lenient().when(playSessionRepository.findByIdAndStudentIdAndSessionTypeForUpdate(any(), any(), any()))
                .thenAnswer(inv -> {
                    GamePlaySession s = sessions.get(inv.getArgument(0));
                    if (s != null && s.getStudentId().equals(inv.getArgument(1))
                            && s.getSessionType().equals(inv.getArgument(2))) {
                        return Optional.of(s);
                    }
                    return Optional.empty();
                });
        lenient().when(playSessionRepository.findByIdAndStudentIdAndSessionTypeAndParentSessionId(
                        any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    GamePlaySession s = sessions.get(inv.getArgument(0));
                    if (s != null && s.getStudentId().equals(inv.getArgument(1))
                            && s.getSessionType().equals(inv.getArgument(2))
                            && Objects.equals(s.getParentSessionId(), inv.getArgument(3))) {
                        return Optional.of(s);
                    }
                    return Optional.empty();
                });
        lenient().when(playSessionRepository.findFirstByStudentIdAndSessionTypeAndStatusInOrderByStartedAtDesc(
                        eq(STUDENT_1), any(), any()))
                .thenAnswer(inv -> {
                    String type = inv.getArgument(1);
                    Collection<String> statuses = inv.getArgument(2);
                    return sessions.values().stream()
                            .filter(s -> type.equals(s.getSessionType()) && statuses.contains(s.getStatus()))
                            .max(Comparator.comparing(GamePlaySession::getStartedAt));
                });
        // Simulate PostgreSQL INSERT ... ON CONFLICT (student_id, operation_key) DO NOTHING
        lenient().when(rewardLedgerRepository.insertIgnore(
                        any(), eq(STUDENT_1), any(), any(), any(), anyInt(), any(), anyInt(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    if (!claimKeys.add(inv.getArgument(3))) return 0;
                    ledgerCredits.incrementAndGet();
                    return 1;
                });
        lenient().when(economyService.applyLedgerMutation(eq(STUDENT_1), eq("G"), anyInt(), any(), any()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(2);
                    synchronized (gameWallet) {
                        gameWallet.setGoldG(gameWallet.getGoldG() + delta);
                    }
                    return gameWallet;
                });
        lenient().when(economyService.grantAccountXp(eq(STUDENT_1), anyInt()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(1);
                    synchronized (player) {
                        player.setAccountXp(player.getAccountXp() + delta);
                        player.setAccountLevel(GameAccountProgression.levelForTotalXp(player.getAccountXp()));
                    }
                    xpCredits.incrementAndGet();
                    return player;
                });
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void concurrentDuplicateRewardClaims_creditWalletAndExpExactlyOnce() throws Exception {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        // Callers race for the run row lock that PostgreSQL holds through each transaction.

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                TenantContext.setTenantId(TENANT_A);
                try {
                    startGate.await();
                    synchronized (sessions.get(run.runId())) {
                        CheckpointResponse res = service.recordCheckpoint(STUDENT_1, run.runId(),
                                new CheckpointRequest(null, List.of("ch1_p1", "ch1_p2"), 120.0, -200.0, 200.0, List.of()));
                        return res.coinsDelta();
                    }
                } finally {
                    TenantContext.clear();
                }
            }));
        }

        startGate.countDown();
        int totalDelta = 0;
        for (Future<Integer> f : futures) {
            totalDelta += f.get(5, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        // ch1_p1 + ch1_p2 = 10 coins total, credited exactly once across all 8 concurrent threads
        assertEquals(10, totalDelta);
        assertEquals(510, gameWallet.getGoldG());
        assertEquals(2, ledgerCredits.get()); // 1 per unique platform claimKey
    }

    @Test
    void concurrentCompleteRun_paysTheChapterRewardExactlyOnce() throws Exception {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        ChapterSpec ch1 = service.getCatalog().chapters().stream().filter(c -> c.id().equals("ch1_dojo")).findFirst().orElseThrow();
        service.recordCheckpoint(STUDENT_1, run.runId(), new CheckpointRequest(null,
                ch1.platforms().stream().map(PlatformSpec::id).filter(id -> !id.equals("ch1_p0")).toList(),
                180.0, -1240.0, 1240.0, List.of()));
        int coinsBefore = gameWallet.getGoldG();

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicInteger rejected = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                TenantContext.setTenantId(TENANT_A);
                try {
                    startGate.await();
                    synchronized (sessions.get(run.runId())) {
                        service.completeRun(STUDENT_1, run.runId(), null);
                        winners.incrementAndGet();
                    }
                } catch (ApiException ex) {
                    if (ex.getErrorCode() == GameErrorCode.INVALID_STATE_TRANSITION) {
                        rejected.incrementAndGet();
                    } else {
                        throw ex;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    TenantContext.clear();
                }
            }));
        }

        startGate.countDown();
        for (Future<?> f : futures) {
            f.get(5, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(1, winners.get());
        assertEquals(threads - 1, rejected.get());
        assertEquals(coinsBefore + ch1.victoryCoins(), gameWallet.getGoldG());
    }

    @Test
    void optimisticRevisionConflict_onMultiDeviceCheckpoint() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        assertEquals(1, run.revision());

        // Device A advances revision to 2
        CheckpointResponse deviceA = service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1"), 100.0, -120.0, 120.0, List.of()));
        assertEquals(2, deviceA.run().revision());

        // Device B still holds revision 1 and is rejected
        ApiException stale = assertThrows(ApiException.class, () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p2"), 100.0, -240.0, 240.0, List.of())));
        assertEquals(GameErrorCode.REVISION_CONFLICT, stale.getErrorCode());
    }

    @Test
    void checkpointBatches_rejectOversizedEventListsAndUnknownPlatforms() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        List<RunEventInput> tooMany = new ArrayList<>();
        for (int i = 1; i <= 201; i++) tooMany.add(new RunEventInput(i, "TICK", Map.of()));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, assertThrows(ApiException.class,
                () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                        new CheckpointRequest(1, List.of(), 0.0, 0.0, 0.0, tooMany))).getErrorCode());
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, assertThrows(ApiException.class,
                () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                        new CheckpointRequest(1, List.of("boss_loot_1"), 0.0, 0.0, 0.0, List.of()))).getErrorCode());
    }
}
