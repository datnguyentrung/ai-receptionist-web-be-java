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

    @PostMapping("/runs/{runId}/complete")
    public CompleteRunResponse completeRun(
            @PathVariable UUID runId,
            @RequestBody(required = false) CompleteRunRequest request
    ) {
        return gameRunService.completeRun(currentStudentId(), runId, request);
    }

    @PostMapping("/runs/{runId}/abandon")
    public AbandonResponse abandonRun(@PathVariable UUID runId) {
        return gameRunService.abandonRun(currentStudentId(), runId);
    }

    @PutMapping("/loadout/skin")
    public ProgressResponse equipSkin(@RequestBody EquipSkinRequest request) {
        return gameRunService.equipSkin(currentStudentId(), request);
    }

    @PostMapping("/shop/skins/{skinId}/unlock")
    public ProgressResponse unlockSkin(@PathVariable String skinId) {
        return gameRunService.unlockSkin(currentStudentId(), skinId);
    }

    @PatchMapping("/tutorial-flags")
    public ProgressResponse updateTutorialFlags(@RequestBody TutorialFlagsRequest request) {
        return gameRunService.updateTutorialFlags(currentStudentId(), request);
    }
}
