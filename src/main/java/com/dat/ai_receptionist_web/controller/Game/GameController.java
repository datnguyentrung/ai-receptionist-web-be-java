package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.service.Game.*;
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
    private final GameMissionAssessmentService missionService;
    private final GameParentAdminService parentAdminService;

    private UUID currentStudentId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    @GetMapping("/catalog/version")
    public Map<String, Object> catalogVersion() {
        return Map.of("version", catalog.getCatalogVersion(), "hash", catalog.getCatalogHash());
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

    @PostMapping("/stamina/potion")
    public Map<String, Object> usePotion(@RequestBody Map<String, Integer> body) {
        int amount = body.getOrDefault("amount", 10);
        int nextSt = economyService.useStaminaPotion(currentStudentId(), amount);
        return Map.of("stamina", nextSt);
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
