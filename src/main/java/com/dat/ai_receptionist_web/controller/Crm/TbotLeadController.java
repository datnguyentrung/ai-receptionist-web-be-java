package com.dat.ai_receptionist_web.controller.Crm;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.service.Crm.LeadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/** Writes require BOTH the authenticated caller's JWT and the trusted TBot service token. */
@RestController
@RequiredArgsConstructor
public class TbotLeadController {
    private final LeadService service;
    @Value("${python-backend.internal-token:${PYTHON_INTERNAL_AUTH_TOKEN:}}")
    private String internalToken;

    @PostMapping("/api/v1/leads/tbot")
    @PreAuthorize("isAuthenticated()")
    public LeadDTO.TbotReceipt create(@Valid @RequestBody LeadDTO.TbotCreateRequest request,
        @RequestHeader(value="X-Internal-Service-Token",required=false) String provided,
        @RequestHeader("X-Tenant-Id") UUID tenant) {
        if(internalToken==null||internalToken.isBlank()||provided==null||
            !MessageDigest.isEqual(internalToken.trim().getBytes(StandardCharsets.UTF_8),provided.trim().getBytes(StandardCharsets.UTF_8))||
            !tenant.equals(TenantContext.requireTenantId()))throw new AccessDeniedException("Trusted TBot context is required");
        var lead=service.createFromTbot(request);
        return new LeadDTO.TbotReceipt(lead.leadId(), lead.intakeChannel(), "REGISTERED", "Thông tin ghi danh đã được ghi nhận.", "LEAD_REGISTERED");
    }
}
