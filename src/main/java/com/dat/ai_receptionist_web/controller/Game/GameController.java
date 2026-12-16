package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.service.Game.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatModels.EngineStepResult;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/game")
@RequiredArgsConstructor
public class GameController {
    private final GameCatalogService catalog;
    private final GameProfileEconomyService economyService;
    private final GameBattleService battleService;
    private final GameMissionAssessmentService missionService;
    private final GameParentAdminService parentAdminService;

    private UUID currentStudentId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    @GetMapping("/catalog/version")
    public Map<String, Object> catalogVersion() {
        return Map.of("version", catalog.getCatalogVersion(), "hash", catalog.getCatalogHash());
    }

    @GetMapping("/bootstrap")
    public Map<String, Object> bootstrap(@RequestParam(required = false) String visualId) {
        return economyService.bootstrapOrGetProfile(currentStudentId(), visualId);
    }

    @GetMapping("/profile")
    public Map<String, Object> getProfile(@RequestParam(required = false) String visualId) {
        return economyService.bootstrapOrGetProfile(currentStudentId(), visualId);
    }

    @GetMapping("/inventory")
    public Object getInventory(@RequestParam(required = false) String itemType) {
        return economyService.getInventory(currentStudentId(), itemType);
    }

    @GetMapping("/ledger")
    public Object getLedger(@RequestParam(required = false) String entryType) {
        return economyService.getRecentLedger(currentStudentId(), entryType);
    }

    @GetMapping("/daily")
    public Object getDailyMissions() {
        return missionService.getOrCreateDailyMissions(currentStudentId());
    }

    @PostMapping("/missions/{group}/quiz/submit")
    public Map<String, Object> submitQuiz(
            @PathVariable String group,
            @RequestBody Map<String, Object> body
    ) {
        @SuppressWarnings("unchecked")
        List<Map<String, String>> answers = (List<Map<String, String>>) body.getOrDefault("answers", List.of());
        String key = String.valueOf(body.getOrDefault("idempotencyKey", UUID.randomUUID().toString()));
        return missionService.submitQuiz(currentStudentId(), group, answers, key);
    }

    @GetMapping("/commander/radar")
    public Object getRadar() {
        return missionService.getRadar(currentStudentId());
    }

    @PostMapping("/heroes/{heroId}/upgrade")
    public Object upgradeHero(@PathVariable String heroId, @RequestBody Map<String, String> body) {
        return economyService.upgradeHero(currentStudentId(), heroId, body.getOrDefault("idempotencyKey", UUID.randomUUID().toString()));
    }

    @PostMapping("/equipment/{equipId}/upgrade")
    public Object upgradeEquipment(@PathVariable String equipId, @RequestBody Map<String, String> body) {
        return economyService.upgradeEquipment(currentStudentId(), equipId, body.getOrDefault("idempotencyKey", UUID.randomUUID().toString()));
    }

    @PostMapping("/equipment/{equipId}/breakthrough")
    public Object breakthroughEquipment(@PathVariable String equipId, @RequestBody Map<String, String> body) {
        return economyService.breakthroughEquipment(currentStudentId(), equipId, body.getOrDefault("idempotencyKey", UUID.randomUUID().toString()));
    }

    @PostMapping("/stamina/potion")
    public Map<String, Object> usePotion(@RequestBody Map<String, Integer> body) {
        int amount = body.getOrDefault("amount", 10);
        int nextSt = economyService.useStaminaPotion(currentStudentId(), amount);
        return Map.of("stamina", nextSt);
    }

    @PostMapping("/battles/start")
    public Map<String, Object> startBattle(@RequestBody Map<String, String> body) {
        return battleService.startBattle(
                currentStudentId(),
                body.getOrDefault("mode", "CAMPAIGN"),
                body.getOrDefault("targetId", "1"),
                body.getOrDefault("difficulty", "STANDARD"),
                body.getOrDefault("idempotencyKey", UUID.randomUUID().toString())
        );
    }

    @GetMapping("/battles/{battleId}/snapshot")
    public Object getBattleSnapshot(@PathVariable UUID battleId) {
        return battleService.getSnapshot(currentStudentId(), battleId);
    }

    @PostMapping("/battles/{battleId}/command")
    public EngineStepResult sendCommand(@PathVariable UUID battleId, @RequestBody Map<String, Object> body) {
        UUID actionId = UUID.fromString(String.valueOf(body.getOrDefault("actionId", UUID.randomUUID().toString())));
        String type = String.valueOf(body.get("type"));
        int expectedVersion = ((Number) body.getOrDefault("expectedVersion", 1)).intValue();
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.getOrDefault("payload", Map.of());
        return battleService.handleCommand(currentStudentId(), battleId, actionId, type, expectedVersion, payload);
    }

    @GetMapping("/parent/policy")
    public Object getParentPolicy() {
        return parentAdminService.getOrCreatePolicy(currentStudentId());
    }

    @PostMapping("/lease/heartbeat")
    public Map<String, Object> heartbeat(@RequestBody Map<String, Object> body) {
        return parentAdminService.heartbeatLease(
                currentStudentId(),
                String.valueOf(body.getOrDefault("sessionToken", "default")),
                Boolean.TRUE.equals(body.get("inBattle")),
                ((Number) body.getOrDefault("elapsedSec", 10)).intValue()
        );
    }
}
