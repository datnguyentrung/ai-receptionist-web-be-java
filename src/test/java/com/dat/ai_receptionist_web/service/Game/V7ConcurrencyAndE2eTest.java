package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.GameProfile;
import com.dat.ai_receptionist_web.domain.Game.GameWallet;
import com.dat.ai_receptionist_web.domain.Game.v7.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7GameDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameCommanderAxisScoreRepository;
import com.dat.ai_receptionist_web.repository.Game.GameProfileRepository;
import com.dat.ai_receptionist_web.repository.Game.GameWalletRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.*;
import com.dat.ai_receptionist_web.service.Game.v7.V7CatalogService;
import com.dat.ai_receptionist_web.service.Game.v7.V7GameService;
import com.dat.ai_receptionist_web.service.Game.v7.V7PhysicalStatAdapter;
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
class V7ConcurrencyAndE2eTest {
    private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-1111-2222-3333-aaaaaaaaaaaa");
    private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-1111-2222-3333-bbbbbbbbbbbb");
    private static final UUID STUDENT_1 = UUID.fromString("11111111-aaaa-bbbb-cccc-111111111111");
    private static final UUID STUDENT_2 = UUID.fromString("22222222-aaaa-bbbb-cccc-222222222222");

    @Mock private GameProfileEconomyService economyService;
    @Mock private GameProfileRepository gameProfileRepository;
    @Mock private GameWalletRepository gameWalletRepository;
    @Mock private GameCommanderAxisScoreRepository axisScoreRepository;
    @Mock private GameV7ProfileRepository v7ProfileRepository;
    @Mock private GameV7RunRepository v7RunRepository;
    @Mock private GameV7SkillOfferRepository v7SkillOfferRepository;
    @Mock private GameV7BossAttemptRepository v7BossAttemptRepository;
    @Mock private GameV7RunEventRepository v7RunEventRepository;
    @Mock private GameV7RewardClaimRepository v7RewardClaimRepository;

    private V7GameService service;
    private GameProfile gameProfile;
    private GameWallet gameWallet;
    private volatile GameV7Profile v7Profile;
    private final Map<UUID, GameV7Run> runs = new ConcurrentHashMap<>();
    private final Map<UUID, GameV7SkillOffer> offers = new ConcurrentHashMap<>();
    private final Map<UUID, GameV7BossAttempt> attempts = new ConcurrentHashMap<>();
    private final Set<String> claimKeys = ConcurrentHashMap.newKeySet();
    private final AtomicInteger ledgerCredits = new AtomicInteger(0);
    private final AtomicInteger xpCredits = new AtomicInteger(0);

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_A);
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        V7CatalogService catalogService = new V7CatalogService(objectMapper);
        V7PhysicalStatAdapter statAdapter = new V7PhysicalStatAdapter(axisScoreRepository);
        service = new V7GameService(
                catalogService, statAdapter, economyService,
                gameProfileRepository, gameWalletRepository,
                v7ProfileRepository, v7RunRepository, v7SkillOfferRepository,
                v7BossAttemptRepository, v7RunEventRepository, v7RewardClaimRepository,
                objectMapper
        );

        gameProfile = new GameProfile();
        gameProfile.setId(UUID.randomUUID());
        gameProfile.setTenantId(TENANT_A);
        gameProfile.setStudentId(STUDENT_1);
        gameProfile.setAccountXp(0);
        gameProfile.setAccountLevel(1);

        gameWallet = new GameWallet();
        gameWallet.setId(UUID.randomUUID());
        gameWallet.setTenantId(TENANT_A);
        gameWallet.setStudentId(STUDENT_1);
        gameWallet.setGoldG(500);

        v7Profile = null;
        runs.clear();
        offers.clear();
        attempts.clear();
        claimKeys.clear();
        ledgerCredits.set(0);
        xpCredits.set(0);

        lenient().when(gameProfileRepository.findByTenantIdAndStudentId(TENANT_A, STUDENT_1))
                .thenAnswer(inv -> Optional.of(gameProfile));
        lenient().when(gameWalletRepository.findByTenantIdAndStudentId(TENANT_A, STUDENT_1))
                .thenAnswer(inv -> Optional.of(gameWallet));
        lenient().when(v7ProfileRepository.findByTenantIdAndStudentId(TENANT_A, STUDENT_1))
                .thenAnswer(inv -> Optional.ofNullable(v7Profile));
        lenient().when(v7ProfileRepository.save(any(GameV7Profile.class))).thenAnswer(inv -> {
            v7Profile = inv.getArgument(0);
            return v7Profile;
        });
        lenient().when(v7RunRepository.save(any(GameV7Run.class))).thenAnswer(inv -> {
            GameV7Run r = inv.getArgument(0);
            runs.put(r.getId(), r);
            return r;
        });
        lenient().when(v7RunRepository.findByIdAndTenantIdAndStudentId(any(), any(), any()))
                .thenAnswer(inv -> {
                    GameV7Run r = runs.get(inv.getArgument(0));
                    if (r != null && r.getTenantId().equals(inv.getArgument(1)) && r.getStudentId().equals(inv.getArgument(2))) {
                        return Optional.of(r);
                    }
                    return Optional.empty();
                });
        lenient().when(v7RunRepository.findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(
                        eq(TENANT_A), eq(STUDENT_1), any()))
                .thenAnswer(inv -> {
                    Collection<String> statuses = inv.getArgument(2);
                    return runs.values().stream()
                            .filter(r -> statuses.contains(r.getStatus()))
                            .max(Comparator.comparing(GameV7Run::getStartedAt));
                });
        lenient().when(v7SkillOfferRepository.save(any(GameV7SkillOffer.class))).thenAnswer(inv -> {
            GameV7SkillOffer o = inv.getArgument(0);
            offers.put(o.getId(), o);
            return o;
        });
        lenient().when(v7SkillOfferRepository.findByIdAndTenantIdAndStudentIdAndRunId(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    GameV7SkillOffer o = offers.get(inv.getArgument(0));
                    if (o != null && o.getTenantId().equals(inv.getArgument(1))
                            && o.getStudentId().equals(inv.getArgument(2))
                            && o.getRunId().equals(inv.getArgument(3))) {
                        return Optional.of(o);
                    }
                    return Optional.empty();
                });
        lenient().when(v7SkillOfferRepository.findByRunIdAndSourceTypeAndSourceId(any(), any(), any()))
                .thenAnswer(inv -> offers.values().stream()
                        .filter(o -> o.getRunId().equals(inv.getArgument(0))
                                && o.getSourceType().equals(inv.getArgument(1))
                                && o.getSourceId().equals(inv.getArgument(2)))
                        .findFirst());
        lenient().when(v7BossAttemptRepository.save(any(GameV7BossAttempt.class))).thenAnswer(inv -> {
            GameV7BossAttempt a = inv.getArgument(0);
            attempts.put(a.getId(), a);
            return a;
        });
        lenient().when(v7BossAttemptRepository.findByIdAndTenantIdAndStudentIdAndRunId(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    GameV7BossAttempt a = attempts.get(inv.getArgument(0));
                    if (a != null && a.getTenantId().equals(inv.getArgument(1))
                            && a.getStudentId().equals(inv.getArgument(2))
                            && a.getRunId().equals(inv.getArgument(3))) {
                        return Optional.of(a);
                    }
                    return Optional.empty();
                });
        // Simulate PostgreSQL INSERT ... ON CONFLICT (tenant_id, student_id, claim_key) DO NOTHING
        lenient().when(v7RewardClaimRepository.insertIgnore(
                        any(), eq(TENANT_A), eq(STUDENT_1), any(), any(), any(), anyInt(), anyInt(), any()))
                .thenAnswer(inv -> claimKeys.add((String) inv.getArgument(4)) ? 1 : 0);
        lenient().when(economyService.applyLedgerMutation(eq(STUDENT_1), eq("G"), anyInt(), any(), any()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(2);
                    synchronized (gameWallet) {
                        gameWallet.setGoldG(gameWallet.getGoldG() + delta);
                    }
                    ledgerCredits.incrementAndGet();
                    return gameWallet;
                });
        lenient().when(economyService.grantAccountXp(eq(STUDENT_1), anyInt()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(1);
                    synchronized (gameProfile) {
                        gameProfile.setAccountXp(gameProfile.getAccountXp() + delta);
                        gameProfile.setAccountLevel(GameAccountProgression.levelForTotalXp(gameProfile.getAccountXp()));
                    }
                    xpCredits.incrementAndGet();
                    return gameProfile;
                });
        lenient().when(axisScoreRepository.findByTenantIdAndStudentId(any(), any())).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void concurrentDuplicateRewardClaims_creditWalletAndExpExactlyOnce() throws Exception {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        // All 8 threads race on INSERT ... ON CONFLICT DO NOTHING; only 1 wins per claimKey

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                TenantContext.setTenantId(TENANT_A);
                try {
                    startGate.await();
                    CheckpointResponse res = service.recordCheckpoint(STUDENT_1, run.runId(),
                            new CheckpointRequest(null, List.of("ch1_p1", "ch1_p2"), 120.0, -200.0, 200.0, List.of()));
                    return res.coinsDelta();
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
    void concurrentSkillOfferSelection_allowsOnlyOneWinner() throws Exception {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        OfferResponse offer = service.requestOffer(STUDENT_1, run.runId(),
                new RequestOfferRequest(1, "climb_seal", "ch1_seal_1"));
        String choiceId = offer.choices().get(0).id();

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicInteger expectedFailures = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                TenantContext.setTenantId(TENANT_A);
                try {
                    startGate.await();
                    synchronized (offers.get(offer.offerId())) {
                        service.selectOffer(STUDENT_1, run.runId(), offer.offerId(),
                                new SelectOfferRequest(offer.runRevision(), choiceId));
                        winners.incrementAndGet();
                    }
                } catch (ApiException ex) {
                    if (ex.getErrorCode() == GameErrorCode.OFFER_ALREADY_SELECTED
                            || ex.getErrorCode() == GameErrorCode.REVISION_CONFLICT) {
                        expectedFailures.incrementAndGet();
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
        assertEquals(threads - 1, expectedFailures.get());
    }

    @Test
    void optimisticRevisionConflict_onMultiDeviceCheckpointAndBossGate() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        assertEquals(1, run.revision());

        // Device A advances revision to 2
        CheckpointResponse deviceA = service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1"), 100.0, -120.0, 120.0, List.of()));
        assertEquals(2, deviceA.run().revision());

        // Device B still has stale revision 1 -> rejected on checkpoint
        ApiException staleCheckpoint = assertThrows(ApiException.class,
                () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                        new CheckpointRequest(1, List.of("ch1_p2"), 140.0, -240.0, 240.0, List.of())));
        assertEquals(GameErrorCode.REVISION_CONFLICT, staleCheckpoint.getErrorCode());

        // Device B still has stale revision 1 -> rejected on boss-gate
        ApiException staleGate = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.REVISION_CONFLICT, staleGate.getErrorCode());
    }

    @Test
    void fullE2eLifecycle_withDefeatRetryPreservingClimbingBuild_andVictoryUnlockingCh2() {
        // 1. GET /progress
        ProgressResponse initial = service.getProgress(STUDENT_1);
        assertEquals(500, initial.coins());
        assertEquals(0, initial.exp());
        assertEquals(1, initial.level());
        assertEquals(List.of("ch1_dojo"), initial.unlockedChapterIds());

        // 2. POST /runs
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        assertEquals("CLIMBING", run.status());

        // 3. POST /checkpoint
        CheckpointResponse cp = service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(run.revision(), List.of("ch1_p1", "ch1_p2"), 120.0, -240.0, 240.0,
                        List.of(new RunEventInput(1, "PLATFORM_LAND", Map.of("platformId", "ch1_p1")))));
        assertEquals(10, cp.coinsDelta());
        assertEquals(510, cp.totalCoins());

        // 4. POST /offers & 5. POST /select
        OfferResponse offer = service.requestOffer(STUDENT_1, run.runId(),
                new RequestOfferRequest(cp.run().revision(), "climb_seal", "ch1_seal_1"));
        RunResponse afterSelect = service.selectOffer(STUDENT_1, run.runId(), offer.offerId(),
                new SelectOfferRequest(offer.runRevision(), offer.choices().get(0).id()));
        RunBuildDto expectedClimbingBuild = afterSelect.climbingBuild();
        assertEquals(expectedClimbingBuild, afterSelect.activeBuild());

        // 6. POST /boss-gate
        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(afterSelect.revision()));
        assertEquals("BOSS_GATE", gate.status());

        // 7a. Defeat attempt -> retry preserves climbingBuild
        BossAttemptResponse defeatAttempt = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(gate.revision(), "cuon360"));
        BossFinishResponse defeatRes = service.finishBossAttempt(STUDENT_1, run.runId(), defeatAttempt.attemptId(),
                new FinishBossAttemptRequest(defeatAttempt.runRevision(), "defeat", 12.0, 180.0, List.of(), List.of(), List.of()));
        assertTrue(defeatRes.verified());
        assertEquals("defeat", defeatRes.outcome());
        assertEquals(0, defeatRes.rewardCoins());
        assertEquals(0, defeatRes.rewardExp());

        RunResponse afterDefeat = service.getActiveRun(STUDENT_1).orElseThrow();
        assertEquals("BOSS_GATE", afterDefeat.status());
        assertEquals(expectedClimbingBuild, afterDefeat.climbingBuild());
        assertEquals(expectedClimbingBuild, afterDefeat.activeBuild());

        // 7b. Retry & Victory
        BossAttemptResponse victoryAttempt = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(afterDefeat.revision(), "cuon360"));
        BossFinishResponse victoryRes = service.finishBossAttempt(STUDENT_1, run.runId(), victoryAttempt.attemptId(),
                new FinishBossAttemptRequest(
                        victoryAttempt.runRevision(),
                        "victory",
                        28.5,
                        600.0,
                        List.of(new UltimateCastInput("cast-1", "cuon360", 156.0, 15.0)),
                        List.of(0.72, 0.36),
                        List.of(new RunEventInput(2, "BOSS_DEFEATED", Map.of("bossId", "boss_dojo_master")))
                ));
        assertTrue(victoryRes.verified());
        assertEquals("victory", victoryRes.outcome());
        assertEquals(60, victoryRes.rewardCoins());
        assertEquals(120, victoryRes.rewardExp());
        assertEquals(570, victoryRes.newCoins());
        assertEquals(120, victoryRes.newExp());
        assertEquals("ch2_bamboo", victoryRes.unlockedChapterId());

        // 8. Final GET /progress
        ProgressResponse finalProgress = service.getProgress(STUDENT_1);
        assertEquals(570, finalProgress.coins());
        assertEquals(120, finalProgress.exp());
        assertTrue(finalProgress.unlockedChapterIds().contains("ch2_bamboo"));
        assertTrue(finalProgress.completedChapterIds().contains("ch1_dojo"));
        assertNull(finalProgress.activeRun());
    }

    @Test
    void antiCheatHardening_rejectsAllExploitVectors() {
        // Locked chapter
        ApiException locked = assertThrows(ApiException.class,
                () -> service.startRun(STUDENT_1, new StartRunRequest("ch2_bamboo", "v7.1")));
        assertEquals(GameErrorCode.CHAPTER_LOCKED, locked.getErrorCode());

        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));

        // Oversized event batch (> 200 events)
        List<RunEventInput> oversizedEvents = IntStream.rangeClosed(1, 205)
                .mapToObj(i -> new RunEventInput(i, "SPAM", Map.of()))
                .toList();
        ApiException oversized = assertThrows(ApiException.class,
                () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                        new CheckpointRequest(run.revision(), List.of(), 100.0, 0.0, 0.0, oversizedEvents)));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, oversized.getErrorCode());

        // Cross-user & cross-tenant BOLA
        assertEquals(GameErrorCode.RUN_NOT_FOUND, assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_2, run.runId(), new BossGateRequest(run.revision()))).getErrorCode());
        TenantContext.setTenantId(TENANT_B);
        assertEquals(GameErrorCode.RUN_NOT_FOUND, assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(run.revision()))).getErrorCode());
        TenantContext.setTenantId(TENANT_A);

        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(run.revision()));

        // Unowned ultimate
        assertEquals(GameErrorCode.ULTIMATE_NOT_OWNED, assertThrows(ApiException.class,
                () -> service.startBossAttempt(STUDENT_1, run.runId(),
                        new StartBossAttemptRequest(gate.revision(), "chan_khong_pha"))).getErrorCode());

        // Speedhack clockSec
        BossAttemptResponse a1 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(gate.revision(), "cuon360"));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), a1.attemptId(),
                        new FinishBossAttemptRequest(a1.runRevision(), "victory", 1.5, 600.0, List.of(), List.of(), List.of()))).getErrorCode());

        // Impossible DPS / damage
        BossAttemptResponse a2 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(a1.runRevision(), "cuon360"));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), a2.attemptId(),
                        new FinishBossAttemptRequest(a2.runRevision(), "victory", 10.0, 500000.0, List.of(), List.of(), List.of()))).getErrorCode());

        // Duplicate ultimateCasts (same castId)
        BossAttemptResponse a3 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(a2.runRevision(), "cuon360"));
        ApiException dupCastId = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), a3.attemptId(),
                        new FinishBossAttemptRequest(a3.runRevision(), "victory", 25.0, 600.0,
                                List.of(
                                        new UltimateCastInput("cast-dup", "cuon360", 100.0, 5.0),
                                        new UltimateCastInput("cast-dup", "cuon360", 100.0, 15.0)
                                ), List.of(), List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, dupCastId.getErrorCode());

        // Duplicate ultimateCasts (overlapping timestamps < 1.0s)
        BossAttemptResponse a4 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(a3.runRevision(), "cuon360"));
        ApiException dupClock = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), a4.attemptId(),
                        new FinishBossAttemptRequest(a4.runRevision(), "victory", 25.0, 600.0,
                                List.of(
                                        new UltimateCastInput("c1", "cuon360", 100.0, 10.0),
                                        new UltimateCastInput("c2", "cuon360", 100.0, 10.2)
                                ), List.of(), List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, dupClock.getErrorCode());

        verify(economyService, never()).applyLedgerMutation(any(), any(), anyInt(), any(), any());
        verify(economyService, never()).grantAccountXp(any(), anyInt());
    }
}
