package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.*;
import com.dat.ai_receptionist_web.service.Game.GameRunService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game")
@RequiredArgsConstructor
public class GameRunController {
    private final GameRunService gameRunService;

    private UUID currentStudentId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    @GetMapping("/catalog")
    public CatalogResponse getCatalog() {
        return gameRunService.getCatalog();
    }

    @GetMapping("/progress")
    public ProgressResponse getProgress() {
        return gameRunService.getProgress(currentStudentId());
    }

    @PostMapping("/runs")
    public RunResponse startRun(@RequestBody StartRunRequest request) {
        return gameRunService.startRun(currentStudentId(), request);
    }

    @GetMapping("/runs/active")
    public ResponseEntity<RunResponse> getActiveRun() {
        return gameRunService.getActiveRun(currentStudentId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/runs/{runId}/checkpoint")
    public CheckpointResponse recordCheckpoint(
            @PathVariable UUID runId,
            @RequestBody CheckpointRequest request
    ) {
        return gameRunService.recordCheckpoint(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/offers")
    public OfferResponse requestOffer(
            @PathVariable UUID runId,
            @RequestBody RequestOfferRequest request
    ) {
        return gameRunService.requestOffer(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/offers/{offerId}/select")
    public RunResponse selectOffer(
            @PathVariable UUID runId,
            @PathVariable UUID offerId,
            @RequestBody SelectOfferRequest request
    ) {
        return gameRunService.selectOffer(currentStudentId(), runId, offerId, request);
    }

    @PostMapping("/runs/{runId}/boss-gate")
    public RunResponse enterBossGate(
            @PathVariable UUID runId,
            @RequestBody(required = false) BossGateRequest request
    ) {
        return gameRunService.enterBossGate(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/boss-attempts")
    public BossAttemptResponse startBossAttempt(
            @PathVariable UUID runId,
            @RequestBody StartBossAttemptRequest request
    ) {
        return gameRunService.startBossAttempt(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/boss-attempts/{attemptId}/finish")
    public BossFinishResponse finishBossAttempt(
            @PathVariable UUID runId,
            @PathVariable UUID attemptId,
            @RequestBody FinishBossAttemptRequest request
    ) {
        return gameRunService.finishBossAttempt(currentStudentId(), runId, attemptId, request);
    }

    @PostMapping("/runs/{runId}/abandon")
    public AbandonResponse abandonRun(@PathVariable UUID runId) {
        return gameRunService.abandonRun(currentStudentId(), runId);
    }

    @PutMapping("/loadout")
    public ProgressResponse equipLoadout(@RequestBody EquipLoadoutRequest request) {
        return gameRunService.equipLoadout(currentStudentId(), request);
    }

    @PutMapping("/loadout/ultimate")
    public ProgressResponse equipUltimate(@RequestBody EquipUltimateRequest request) {
        return gameRunService.equipUltimate(currentStudentId(), request);
    }

    @PutMapping("/loadout/skin")
    public ProgressResponse equipSkin(@RequestBody EquipSkinRequest request) {
        return gameRunService.equipSkin(currentStudentId(), request);
    }

    @PostMapping("/shop/skins/{skinId}/unlock")
    public ProgressResponse unlockSkin(@PathVariable String skinId) {
        return gameRunService.unlockSkin(currentStudentId(), skinId);
    }

    @PostMapping("/shop/techniques/{techniqueId}/purchase")
    public ProgressResponse purchaseTechnique(
            @PathVariable String techniqueId,
            @RequestBody(required = false) PurchaseTechniqueRequest request) {
        return gameRunService.purchaseTechnique(
                currentStudentId(),
                techniqueId,
                request != null ? request.idempotencyKey() : null);
    }

    @PatchMapping("/tutorial-flags")
    public ProgressResponse updateTutorialFlags(@RequestBody TutorialFlagsRequest request) {
        return gameRunService.updateTutorialFlags(currentStudentId(), request);
    }
}
