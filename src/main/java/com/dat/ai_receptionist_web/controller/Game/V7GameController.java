package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.dto.Game.v7.V7GameDtos.*;
import com.dat.ai_receptionist_web.service.Game.v7.V7GameService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/v7")
@RequiredArgsConstructor
public class V7GameController {
    private final V7GameService v7GameService;

    private UUID currentStudentId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    @GetMapping("/catalog")
    public CatalogResponse getCatalog() {
        return v7GameService.getCatalog();
    }

    @GetMapping("/progress")
    public ProgressResponse getProgress() {
        return v7GameService.getProgress(currentStudentId());
    }

    @PostMapping("/runs")
    public RunResponse startRun(@RequestBody StartRunRequest request) {
        return v7GameService.startRun(currentStudentId(), request);
    }

    @GetMapping("/runs/active")
    public ResponseEntity<RunResponse> getActiveRun() {
        return v7GameService.getActiveRun(currentStudentId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/runs/{runId}/checkpoint")
    public CheckpointResponse recordCheckpoint(
            @PathVariable UUID runId,
            @RequestBody CheckpointRequest request
    ) {
        return v7GameService.recordCheckpoint(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/offers")
    public OfferResponse requestOffer(
            @PathVariable UUID runId,
            @RequestBody RequestOfferRequest request
    ) {
        return v7GameService.requestOffer(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/offers/{offerId}/select")
    public RunResponse selectOffer(
            @PathVariable UUID runId,
            @PathVariable UUID offerId,
            @RequestBody SelectOfferRequest request
    ) {
        return v7GameService.selectOffer(currentStudentId(), runId, offerId, request);
    }

    @PostMapping("/runs/{runId}/boss-gate")
    public RunResponse enterBossGate(
            @PathVariable UUID runId,
            @RequestBody(required = false) BossGateRequest request
    ) {
        return v7GameService.enterBossGate(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/boss-attempts")
    public BossAttemptResponse startBossAttempt(
            @PathVariable UUID runId,
            @RequestBody StartBossAttemptRequest request
    ) {
        return v7GameService.startBossAttempt(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/boss-attempts/{attemptId}/finish")
    public BossFinishResponse finishBossAttempt(
            @PathVariable UUID runId,
            @PathVariable UUID attemptId,
            @RequestBody FinishBossAttemptRequest request
    ) {
        return v7GameService.finishBossAttempt(currentStudentId(), runId, attemptId, request);
    }

    @PostMapping("/runs/{runId}/abandon")
    public AbandonResponse abandonRun(@PathVariable UUID runId) {
        return v7GameService.abandonRun(currentStudentId(), runId);
    }

    @PutMapping("/loadout/ultimate")
    public ProgressResponse equipUltimate(@RequestBody EquipUltimateRequest request) {
        return v7GameService.equipUltimate(currentStudentId(), request);
    }

    @PutMapping("/loadout/skin")
    public ProgressResponse equipSkin(@RequestBody EquipSkinRequest request) {
        return v7GameService.equipSkin(currentStudentId(), request);
    }

    @PostMapping("/shop/skins/{skinId}/unlock")
    public ProgressResponse unlockSkin(@PathVariable String skinId) {
        return v7GameService.unlockSkin(currentStudentId(), skinId);
    }

    @PatchMapping("/tutorial-flags")
    public ProgressResponse updateTutorialFlags(@RequestBody TutorialFlagsRequest request) {
        return v7GameService.updateTutorialFlags(currentStudentId(), request);
    }
}
