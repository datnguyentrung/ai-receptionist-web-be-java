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
class GameSecurityAndVerificationTest {
    private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID STUDENT_1 = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID STUDENT_2 = UUID.fromString("66666666-7777-8888-9999-000000000000");

    @Mock private GameProfileEconomyService economyService;
    @Mock private GamePlayerRepository playerRepository;
    @Mock private GameWalletRepository gameWalletRepository;
    @Mock private GamePlayerStatsRepository playerStatsRepository;
    @Mock private GamePlaySessionRepository playSessionRepository;
    @Mock private GamePlayEventRepository playEventRepository;
    @Mock private GameRewardLedgerRepository rewardLedgerRepository;

    private GameRunService service;
    private GamePlayer player;
    private final Map<UUID, GamePlaySession> sessions = new HashMap<>();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT_A);
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        GameAdventureCatalogService catalogService = new GameAdventureCatalogService(objectMapper);
        GamePhysicalStatAdapter statAdapter = new GamePhysicalStatAdapter(playerStatsRepository);
        service = new GameRunService(
                catalogService, statAdapter, economyService,
                playerRepository, gameWalletRepository,
                playSessionRepository, playEventRepository,
                objectMapper
        );

        player = new GamePlayer();
        player.setId(UUID.randomUUID());
        player.setStudentId(STUDENT_1);
        player.setAccountLevel(1);
        player.setAccountXp(0);
        player.setVersion(1);

        GameWallet gw = new GameWallet();
        gw.setId(UUID.randomUUID());
        gw.setStudentId(STUDENT_1);
        gw.setGoldG(500);

        sessions.clear();

        lenient().when(playerRepository.findByStudentId(STUDENT_1)).thenAnswer(inv -> Optional.of(player));
        lenient().when(playerRepository.save(any(GamePlayer.class))).thenAnswer(inv -> {
            player = inv.getArgument(0);
            return player;
        });
        lenient().when(gameWalletRepository.findByStudentId(STUDENT_1)).thenReturn(Optional.of(gw));
        lenient().when(economyService.getOrCreateWallet(STUDENT_1)).thenReturn(gw);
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
        lenient().when(playerStatsRepository.findByStudentId(any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void catalogVersionMismatch_isRejectedWith409() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v6.0")));
        assertEquals(GameErrorCode.CATALOG_VERSION_MISMATCH, ex.getErrorCode());
    }

    @Test
    void lockedChapter_cannotBeStarted() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.startRun(STUDENT_1, new StartRunRequest("ch2_bamboo", "adventure.1")));
        assertEquals(GameErrorCode.CHAPTER_LOCKED, ex.getErrorCode());
    }

    @Test
    void bolaProtection_crossUserAccessDenied() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.1"));

        // Different user is denied
        ApiException crossUser = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_2, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.RUN_NOT_FOUND, crossUser.getErrorCode());

        // Same studentId across tenant contexts shares global game state
        TenantContext.setTenantId(TENANT_B);
        RunResponse sameUser = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));
        assertEquals("BOSS_GATE", sameUser.status());
    }

    @Test
    void invalidSkillChoice_andDoubleSelectionAreRejected() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.1"));
        OfferResponse offer = service.requestOffer(STUDENT_1, run.runId(),
                new RequestOfferRequest(1, "climb_seal", "ch1_seal_1"));

        ApiException invalid = assertThrows(ApiException.class,
                () -> service.selectOffer(STUDENT_1, run.runId(), offer.offerId(),
                        new SelectOfferRequest(offer.runRevision(), "hacked_skill")));
        assertEquals(GameErrorCode.INVALID_SKILL_CHOICE, invalid.getErrorCode());

        RunResponse afterSelect = service.selectOffer(STUDENT_1, run.runId(), offer.offerId(),
                new SelectOfferRequest(offer.runRevision(), offer.choices().get(0).id()));

        ApiException doubleSelect = assertThrows(ApiException.class,
                () -> service.selectOffer(STUDENT_1, run.runId(), offer.offerId(),
                        new SelectOfferRequest(afterSelect.revision(), offer.choices().get(0).id())));
        assertEquals(GameErrorCode.OFFER_ALREADY_SELECTED, doubleSelect.getErrorCode());
    }

    @Test
    void unownedUltimate_isRejectedAtBossAttemptStart() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.1"));
        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.startBossAttempt(STUDENT_1, run.runId(),
                        new StartBossAttemptRequest(gate.revision(), "chan_khong_pha", null)));
        assertEquals(GameErrorCode.ULTIMATE_NOT_OWNED, ex.getErrorCode());
    }

    @Test
    void antiCheat_rejectsSpeedhackAndImpossibleDamageWithZeroRewards() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.1"));
        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));
        BossAttemptResponse attempt1 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(gate.revision(), "cuon360", null));

        // Speedhack: 1.0s clear time
        ApiException speedhack = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), attempt1.attemptId(),
                        new FinishBossAttemptRequest(
                                attempt1.runRevision(), "victory", 1.0, 560.0, List.of(), List.of(), List.of(), null, null, null, null)));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, speedhack.getErrorCode());
        verify(economyService, never()).applyLedgerMutation(any(), any(), anyInt(), any(), any());

        // Impossible damage: 999999 damage in 10 seconds
        BossAttemptResponse attempt2 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(attempt1.runRevision(), "cuon360", null));
        ApiException impossibleDmg = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), attempt2.attemptId(),
                        new FinishBossAttemptRequest(
                                attempt2.runRevision(), "victory", 10.0, 999999.0, List.of(), List.of(), List.of(), null, null, null, null)));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, impossibleDmg.getErrorCode());
        verify(economyService, never()).grantAccountXp(any(), anyInt());
    }

    @Test
    void revisionConflict_rejectsStaleRevision() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.1"));
        service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.REVISION_CONFLICT, ex.getErrorCode());
    }
}
