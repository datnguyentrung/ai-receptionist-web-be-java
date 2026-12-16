package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.GetCharacterStatsAndFormResponse;
import com.dat.ai_receptionist_web.service.Game.v7.V7CharacterStatFormService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/v7/missions/profile")
@RequiredArgsConstructor
public class V7MissionProfileController {
    private final V7CharacterStatFormService statFormService;

    @GetMapping("/stats")
    public GetCharacterStatsAndFormResponse getStatsAndForm() {
        UUID tenantId = TenantContext.requireTenantId();
        UUID studentId = SecurityUtil.getCurrentUserId().orElseThrow();
        return statFormService.getCharacterStatsAndForm(tenantId, studentId);
    }
}
