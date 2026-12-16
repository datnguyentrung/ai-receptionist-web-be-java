package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.GameCommanderAxisScore;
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

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class V7GameServiceTest {
    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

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
    @Mock private GameV7StudentStatFormRepository v7StudentStatFormRepository;

    private ObjectMapper objectMapper;
    private V7CatalogService catalogService;
    private V7PhysicalStatAdapter statAdapter;
    private V7GameService service;

    private GameProfile gameProfile;
    private GameWallet gameWallet;
    private GameV7Profile v7Profile;
    private final Map<UUID, GameV7Run> runs = new HashMap<>();
    private final Map<UUID, GameV7SkillOffer> offers = new HashMap<>();
    private final Map<UUID, GameV7BossAttempt> attempts = new HashMap<>();
    private final Set<String> claimKeys = new HashSet<>();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_ID);
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        catalogService = new V7CatalogService(objectMapper);
        statAdapter = new V7PhysicalStatAdapter(axisScoreRepository, v7StudentStatFormRepository);
        service = new V7GameService(
                catalogService, statAdapter, economyService,
                gameProfileRepository, gameWalletRepository,
                v7ProfileRepository, v7RunRepository, v7SkillOfferRepository,
                v7BossAttemptRepository, v7RunEventRepository, v7RewardClaimRepository,
                objectMapper
        );

        gameProfile = new GameProfile();
        gameProfile.setId(UUID.randomUUID());
        gameProfile.setTenantId(TENANT_ID);
        gameProfile.setStudentId(STUDENT_ID);
        gameProfile.setAccountXp(0);
        gameProfile.setAccountLevel(1);

        gameWallet = new GameWallet();
        gameWallet.setId(UUID.randomUUID());
        gameWallet.setTenantId(TENANT_ID);
        gameWallet.setStudentId(STUDENT_ID);
        gameWallet.setGoldG(500);

        v7Profile = null;
        runs.clear();
        offers.clear();
        attempts.clear();
        claimKeys.clear();

        lenient().when(gameProfileRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.of(gameProfile));
        lenient().when(gameWalletRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenAnswer(inv -> Optional.of(gameWallet));
        lenient().when(v7ProfileRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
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
        lenient().when(v7RunRepository.findByIdAndTenantIdAndStudentId(any(), eq(TENANT_ID), eq(STUDENT_ID)))
                .thenAnswer(inv -> Optional.ofNullable(runs.get(inv.getArgument(0))));
        lenient().when(v7RunRepository.findFirstByTenantIdAndStudentIdAndStatusInOrderByStartedAtDesc(
                        eq(TENANT_ID), eq(STUDENT_ID), any()))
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
        lenient().when(v7SkillOfferRepository.findByIdAndTenantIdAndStudentIdAndRunId(any(), eq(TENANT_ID), eq(STUDENT_ID), any()))
                .thenAnswer(inv -> {
                    GameV7SkillOffer o = offers.get(inv.getArgument(0));
                    return (o != null && o.getRunId().equals(inv.getArgument(3))) ? Optional.of(o) : Optional.empty();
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
        lenient().when(v7BossAttemptRepository.findByIdAndTenantIdAndStudentIdAndRunId(any(), eq(TENANT_ID), eq(STUDENT_ID), any()))
                .thenAnswer(inv -> {
                    GameV7BossAttempt a = attempts.get(inv.getArgument(0));
                    return (a != null && a.getRunId().equals(inv.getArgument(3))) ? Optional.of(a) : Optional.empty();
                });
        lenient().when(v7RewardClaimRepository.insertIgnore(
                        any(), eq(TENANT_ID), eq(STUDENT_ID), any(), any(), any(), anyInt(), anyInt(), any()))
                .thenAnswer(inv -> claimKeys.add((String) inv.getArgument(4)) ? 1 : 0);
        lenient().when(economyService.applyLedgerMutation(eq(STUDENT_ID), eq("G"), anyInt(), any(), any()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(2);
                    gameWallet.setGoldG(gameWallet.getGoldG() + delta);
                    return gameWallet;
                });
        lenient().when(economyService.grantAccountXp(eq(STUDENT_ID), anyInt()))
                .thenAnswer(inv -> {
                    int delta = inv.getArgument(1);
                    gameProfile.setAccountXp(gameProfile.getAccountXp() + delta);
                    gameProfile.setAccountLevel(GameAccountProgression.levelForTotalXp(gameProfile.getAccountXp()));
                    return gameProfile;
                });
        lenient().when(axisScoreRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void progressInitialization_isIdempotentAndProvidesDefaultStats() {
        ProgressResponse first = service.getProgress(STUDENT_ID);
        assertEquals("v7.1", first.catalogVersion());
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
    void physicalStatAdapter_mapsBoundedStatsAndPrefersConfirmedScoreB() {
        GameCommanderAxisScore str = new GameCommanderAxisScore();
        str.setAxis("STRENGTH");
        str.setConfirmedScoreB(100);
        GameCommanderAxisScore end = new GameCommanderAxisScore();
        end.setAxis("ENDURANCE");
        end.setConfirmedScoreB(0);
        GameCommanderAxisScore spd = new GameCommanderAxisScore();
        spd.setAxis("SPEED");
        spd.setProvisionalScoreA(100);
        GameCommanderAxisScore flx = new GameCommanderAxisScore();
        flx.setAxis("FLEXIBILITY");
        flx.setConfirmedScoreB(100);

        when(axisScoreRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(List.of(str, end, spd, flx));

        PhysicalSnapshotDto snap = statAdapter.loadPhysicalSnapshot(TENANT_ID, STUDENT_ID);
        CombatStatsDto stats = statAdapter.mapToCombatStats(snap);

        assertEquals("assessment", snap.source());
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
        RunResponse run = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "v7.1"));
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
                new StartBossAttemptRequest(gateRun.revision(), "cuon360"));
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
                        List.of()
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
        GameV7StudentStatForm statForm = new GameV7StudentStatForm();
        statForm.setId(UUID.randomUUID());
        statForm.setTenantId(TENANT_ID);
        statForm.setStudentId(STUDENT_ID);
        statForm.setPStr(50.0);
        statForm.setPEnd(50.0);
        statForm.setPSpd(50.0);
        statForm.setPRef(50.0);
        statForm.setPAcc(50.0);
        statForm.setPInt(50.0);
        when(v7StudentStatFormRepository.findByTenantIdAndStudentId(TENANT_ID, STUDENT_ID))
                .thenReturn(Optional.of(statForm));

        service.getProgress(STUDENT_ID);
        RunResponse run1 = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "v7.1"));
        assertEquals(50.0, run1.physicalSnapshot().strength(), 0.01);

        // Simulate verified mission reward increasing STR from 50 -> 90 while run1 is active
        statForm.setPStr(90.0);
        statForm.setRevision(2);

        RunResponse activeAfterGrowth = service.getActiveRun(STUDENT_ID).orElseThrow();
        assertEquals(run1.runId(), activeAfterGrowth.runId());
        assertEquals(50.0, activeAfterGrowth.physicalSnapshot().strength(), 0.01);

        // Starting a new run picks up the updated 90.0 STR
        RunResponse run2 = service.startRun(STUDENT_ID, new StartRunRequest("ch1_dojo", "v7.1"));
        assertNotEquals(run1.runId(), run2.runId());
        assertEquals(90.0, run2.physicalSnapshot().strength(), 0.01);
    }
}
