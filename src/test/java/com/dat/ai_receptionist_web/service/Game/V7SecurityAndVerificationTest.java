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

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class V7SecurityAndVerificationTest {
    private static final UUID TENANT_A = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID TENANT_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID STUDENT_1 = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID STUDENT_2 = UUID.fromString("66666666-7777-8888-9999-000000000000");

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
    private GameV7Profile v7Profile;
    private final Map<UUID, GameV7Run> runs = new HashMap<>();
    private final Map<UUID, GameV7SkillOffer> offers = new HashMap<>();
    private final Map<UUID, GameV7BossAttempt> attempts = new HashMap<>();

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

        GameProfile gp = new GameProfile();
        gp.setId(UUID.randomUUID());
        gp.setTenantId(TENANT_A);
        gp.setStudentId(STUDENT_1);
        gp.setAccountLevel(1);
        gp.setAccountXp(0);

        GameWallet gw = new GameWallet();
        gw.setId(UUID.randomUUID());
        gw.setTenantId(TENANT_A);
        gw.setStudentId(STUDENT_1);
        gw.setGoldG(500);

        lenient().when(gameProfileRepository.findByTenantIdAndStudentId(TENANT_A, STUDENT_1)).thenReturn(Optional.of(gp));
        lenient().when(gameWalletRepository.findByTenantIdAndStudentId(TENANT_A, STUDENT_1)).thenReturn(Optional.of(gw));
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
        lenient().when(axisScoreRepository.findByTenantIdAndStudentId(any(), any())).thenReturn(List.of());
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
                () -> service.startRun(STUDENT_1, new StartRunRequest("ch2_bamboo", "v7.1")));
        assertEquals(GameErrorCode.CHAPTER_LOCKED, ex.getErrorCode());
    }

    @Test
    void bolaProtection_crossUserAndCrossTenantAccessDenied() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));

        // Different user in same tenant
        ApiException crossUser = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_2, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.RUN_NOT_FOUND, crossUser.getErrorCode());

        // Same user ID in different tenant
        TenantContext.setTenantId(TENANT_B);
        ApiException crossTenant = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.RUN_NOT_FOUND, crossTenant.getErrorCode());
    }

    @Test
    void invalidSkillChoice_andDoubleSelectionAreRejected() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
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
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.startBossAttempt(STUDENT_1, run.runId(),
                        new StartBossAttemptRequest(gate.revision(), "chan_khong_pha")));
        assertEquals(GameErrorCode.ULTIMATE_NOT_OWNED, ex.getErrorCode());
    }

    @Test
    void antiCheat_rejectsSpeedhackAndImpossibleDamageWithZeroRewards() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        RunResponse gate = service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));
        BossAttemptResponse attempt1 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(gate.revision(), "cuon360"));

        // Speedhack: 1.0s clear time
        ApiException speedhack = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), attempt1.attemptId(),
                        new FinishBossAttemptRequest(
                                attempt1.runRevision(), "victory", 1.0, 560.0, List.of(), List.of(), List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, speedhack.getErrorCode());
        verify(economyService, never()).applyLedgerMutation(any(), any(), anyInt(), any(), any());

        // Impossible damage: 999999 damage in 10 seconds
        BossAttemptResponse attempt2 = service.startBossAttempt(STUDENT_1, run.runId(),
                new StartBossAttemptRequest(attempt1.runRevision(), "cuon360"));
        ApiException impossibleDmg = assertThrows(ApiException.class,
                () -> service.finishBossAttempt(STUDENT_1, run.runId(), attempt2.attemptId(),
                        new FinishBossAttemptRequest(
                                attempt2.runRevision(), "victory", 10.0, 999999.0, List.of(), List.of(), List.of())));
        assertEquals(GameErrorCode.VERIFICATION_REJECTED, impossibleDmg.getErrorCode());
        verify(economyService, never()).grantAccountXp(any(), anyInt());
    }

    @Test
    void revisionConflict_rejectsStaleRevision() {
        RunResponse run = service.startRun(STUDENT_1, new StartRunRequest("ch1_dojo", "v7.1"));
        service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.enterBossGate(STUDENT_1, run.runId(), new BossGateRequest(1)));
        assertEquals(GameErrorCode.REVISION_CONFLICT, ex.getErrorCode());
    }
}
