package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.GetCharacterStatsAndFormResponse;
import com.dat.ai_receptionist_web.service.Game.GameCharacterStatFormService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/missions/profile")
@RequiredArgsConstructor
public class GameMissionProfileController {
    private final GameCharacterStatFormService statFormService;

    @GetMapping("/stats")
    public GetCharacterStatsAndFormResponse getStatsAndForm() {
        UUID tenantId = TenantContext.requireTenantId();
        UUID studentId = SecurityUtil.getCurrentUserId().orElseThrow();
        return statFormService.getCharacterStatsAndForm(tenantId, studentId);
    }
}
