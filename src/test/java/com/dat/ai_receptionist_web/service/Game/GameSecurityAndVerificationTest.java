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
        service = new GameRunService(
                catalogService, economyService,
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
                () -> service.startRun(STUDENT_1, new StartRunRequest("ch2_bamboo", "adventure.2")));
        assertEquals(GameErrorCode.CHAPTER_LOCKED, ex.getErrorCode());
    }

    @Test
    void bolaProtection_crossUserAccessDenied() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        CheckpointRequest cp = new CheckpointRequest(1, List.of("ch1_p1"), 1.0, -1.0, 1.0, List.of());

        // Different user is denied for every run-scoped operation
        assertEquals(GameErrorCode.RUN_NOT_FOUND,
                assertThrows(ApiException.class, () -> service.recordCheckpoint(STUDENT_2, run.runId(), cp)).getErrorCode());
        assertEquals(GameErrorCode.RUN_NOT_FOUND,
                assertThrows(ApiException.class, () -> service.completeRun(STUDENT_2, run.runId(), null)).getErrorCode());
        assertEquals(GameErrorCode.RUN_NOT_FOUND,
                assertThrows(ApiException.class, () -> service.abandonRun(STUDENT_2, run.runId())).getErrorCode());

        // Same studentId across tenant contexts shares global game state
        TenantContext.setTenantId(TENANT_B);
        CheckpointResponse sameUser = service.recordCheckpoint(STUDENT_1, run.runId(), cp);
        assertEquals("CLIMBING", sameUser.run().status());
    }

    @Test
    void revisionConflict_rejectsStaleRevision() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "adventure.2"));
        service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p1"), 1.0, -1.0, 1.0, List.of()));

        ApiException ex = assertThrows(ApiException.class, () -> service.recordCheckpoint(STUDENT_1, run.runId(),
                new CheckpointRequest(1, List.of("ch1_p2"), 1.0, -1.0, 1.0, List.of())));
        assertEquals(GameErrorCode.REVISION_CONFLICT, ex.getErrorCode());
    }
}
